/*
 * Copyright 2018 Dmytro Ponomarenko
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.dimowner.audiorecorder.data.database;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.database.SQLException;
import android.net.Uri;
import android.provider.DocumentsContract;

import com.dimowner.audiorecorder.ARApplication;
import com.dimowner.audiorecorder.AppConstants;
import com.dimowner.audiorecorder.data.FileRepository;
import com.dimowner.audiorecorder.data.Prefs;
import com.dimowner.audiorecorder.exception.FailedToRestoreRecord;
import com.dimowner.audiorecorder.util.FileUtil;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import timber.log.Timber;

import static com.dimowner.audiorecorder.data.database.SQLiteHelper.COLUMN_PATH;

import androidx.annotation.VisibleForTesting;

public class LocalRepositoryImpl implements LocalRepository {

//**
// EXAMPLE
// 			LocalRepository rep = new LocalRepositoryImpl(new RecordsDataSource(getApplicationContext()));
//				rep.open();
//				rep.insertRecord(new Record(
//						Record.NO_ID,
//						"audio_rec_1542035885701.m4a",
//						new Date().getTime(),
//						"/storage/emulated/0/Android/data/com.dimowner.audiorecorder.debug/files/Music/records/audio_rec_1542035885701.m4a",
//						new int[] {10, 20, 30, 40, 50, 45, 81}
//						));
//
//				List<Record> recordList = rep.getAllRecords();
//				Timber.v("All records size: "+ recordList.size() + " 0 pos: " + recordList.get(0).toString());
//				rep.close();
//
// */

	private final RecordsDataSource dataSource;

	private final TrashDataSource trashDataSource;

	private final FileRepository fileRepository;

	private final Prefs prefs;

	/** Application context kept for SAF-aware file-existence checks. */
	private final Context appContext;

	private volatile static LocalRepositoryImpl instance;

	private OnRecordsLostListener onLostRecordsListener;

	private LocalRepositoryImpl(Context appContext, RecordsDataSource dataSource, TrashDataSource trashDataSource, FileRepository fileRepository, Prefs prefs) {
		this.appContext = appContext;
		this.dataSource = dataSource;
		this.trashDataSource = trashDataSource;
		this.fileRepository = fileRepository;
		this.prefs = prefs;
	}

	public static LocalRepositoryImpl getInstance(Context appContext, RecordsDataSource source, TrashDataSource trashSource, FileRepository fileRepository, Prefs prefs) {
		if (instance == null) {
			synchronized (LocalRepositoryImpl.class) {
				if (instance == null) {
					instance = new LocalRepositoryImpl(appContext, source, trashSource, fileRepository, prefs);
					instance.removeOutdatedTrashRecords();
				}
			}
		}
		return instance;
	}

	@VisibleForTesting
	public static void clearInstance() {
		if (instance != null) {
			synchronized (LocalRepositoryImpl.class) {
				instance = null;
			}
		}
	}

	public void open() {
		dataSource.open();
		trashDataSource.open();
	}

	public void close() {
		dataSource.close();
		trashDataSource.close();
	}

	public Record getRecord(int id) {
		if (!dataSource.isOpen()) {
			dataSource.open();
		}
		Record r = dataSource.getItem(id);
		if (r != null) {
			List<Record> l = new ArrayList<>(1);
			l.add(r);
			checkForLostRecords(l);
			return r;
		}
		return null;
	}

	@Override
	public Record findRecordByPath(String path) {
		if (!dataSource.isOpen()) {
			dataSource.open();
		}
		if (path.contains("'")) {
			path = path.replace("'", "''");
		}
		List<Record> records = dataSource.getItems(COLUMN_PATH + " = '" + path + "'");
		if (records.isEmpty()) {
			return null;
		} else {
			return records.get(0);
		}
	}

	@Override
	public List<Record> findRecordsByPath(String path) {
		if (!dataSource.isOpen()) {
			dataSource.open();
		}
		if (path.contains("'")) {
			path = path.replace("'", "''");
		}
		return dataSource.getItems(COLUMN_PATH + " LIKE '%" + path + "%'");
	}

	@Override
	public boolean hasRecordsWithPath(String path) {
		if (!dataSource.isOpen()) {
			dataSource.open();
		}
		if (path.contains("'")) {
			path = path.replace("'", "''");
		}
		List<Record> records = dataSource.getItems(COLUMN_PATH + " LIKE '%" + path + "%' LIMIT 1");
		return records.size() > 0;
	}

	@Override
	public Record getTrashRecord(int id) {
		if (!trashDataSource.isOpen()) {
			trashDataSource.open();
		}
		return trashDataSource.getItem(id);
	}

	public Record insertRecord(Record record) {
		if (!dataSource.isOpen()) {
			dataSource.open();
		}
		return dataSource.insertItem(record);
	}

	@Override
	public boolean updateRecord(Record record) {
		if (!dataSource.isOpen()) {
			dataSource.open();
		}
		//If updated record count is more than 0, then update is successful.
		return (dataSource.updateItem(record) > 0);
	}

	@Override
	public boolean updateTrashRecord(Record record) {
		if (!trashDataSource.isOpen()) {
			trashDataSource.open();
		}
		//If updated record count is more than 0, then update is successful.
		return (trashDataSource.updateItem(record) > 0);
	}

	@Override
	public Record insertEmptyFile(String path) throws IOException {
		if (path != null && !path.isEmpty()) {
			File file = new File(path);
			Record record = new Record(
					Record.NO_ID,
					FileUtil.removeFileExtension(file.getName()),
					0, //mills
					file.lastModified(),
					new Date().getTime(),
					Long.MAX_VALUE,
					path,
					prefs.getSettingRecordingFormat(),
					0,
					prefs.getSettingSampleRate(),
					prefs.getSettingChannelCount(),
					prefs.getSettingBitrate(),
					false,
					false,
					new int[ARApplication.getLongWaveformSampleCount()]);
			Record r = insertRecord(record);
			if (r != null) {
				return r;
			} else {
				Timber.e("Failed to insert record into local database!");
			}
		} else {
			Timber.e("Unable to read sound file by specified path!");
			throw new IOException("Unable to read sound file by specified path!");
		}
		return null;
	}

	public List<Record> getAllRecords() {
		if (!dataSource.isOpen()) {
			dataSource.open();
		}
		List<Record> list = dataSource.getAll();
		checkForLostRecords(list);
		return list;
	}

	@Override
	public List<Integer> getAllItemsIds() {
		if (!dataSource.isOpen()) {
			dataSource.open();
		}
		return dataSource.getAllItemsIds();
	}

	@Override
	public List<Record> getRecords(int page) {
		if (!dataSource.isOpen()) {
			dataSource.open();
		}
		List<Record> list = dataSource.getRecords(page);
		checkForLostRecords(list);
		return list;
	}

	@Override
	public List<Record> getRecords(int page, int order) {
		if (!dataSource.isOpen()) {
			dataSource.open();
		}
		String orderStr;
		switch (order) {
			case AppConstants.SORT_NAME:
				orderStr = SQLiteHelper.COLUMN_NAME + " ASC";
				break;
			case AppConstants.SORT_NAME_DESC:
				orderStr = SQLiteHelper.COLUMN_NAME + " DESC";
				break;
			case AppConstants.SORT_DURATION:
				orderStr = SQLiteHelper.COLUMN_DURATION + " DESC";
				break;
			case AppConstants.SORT_DURATION_DESC:
				orderStr = SQLiteHelper.COLUMN_DURATION + " ASC";
				break;
			case AppConstants.SORT_DATE_DESC:
				orderStr = SQLiteHelper.COLUMN_DATE_ADDED + " ASC";
				break;
			case AppConstants.SORT_DATE:
			default:
				orderStr = SQLiteHelper.COLUMN_DATE_ADDED + " DESC";
		}
		List<Record> list = dataSource.getRecords(page, orderStr);
		checkForLostRecords(list);
		return list;
	}

	@Override
	public Record getLastRecord() {
		if (!dataSource.isOpen()) {
			dataSource.open();
		}
		Cursor c = dataSource.queryLocal("SELECT * FROM " + SQLiteHelper.TABLE_RECORDS +
				" ORDER BY " + SQLiteHelper.COLUMN_ID + " DESC LIMIT 1");
		if (c != null && c.moveToFirst()) {
			Record r = dataSource.recordToItem(c);
			if (!isFileExists(r.getPath())) {
				List<Record> l = new ArrayList<>(1);
				l.add(r);
				checkForLostRecords(l);
			}
			return r;
		} else {
			return null;
		}
	}

	/**
	 * Check whether a record file exists.  Supports two backends:
	 * <ul>
	 *     <li>Regular {@link File} path: standard {@code File.exists()}.</li>
	 *     <li>SAF display path (e.g. {@code /storage/primary/Note/foo.m4a}) when the
	 *         app is in SAF mode: reconstruct the SAF document URI from the tree URI
	 *         and probe it via {@link ContentResolver}. This is required on
	 *         Android 11+ where direct File access to public folders is blocked even
	 *         though the file genuinely exists.</li>
	 * </ul>
	 *
	 * <p>Returning false here triggers the "Some of your recordings have been deleted
	 * or moved" dialog, so a false negative is user-visible — we err on the side of
	 * "exists" when both probes are inconclusive.
	 */
	private boolean isFileExists(String path) {
		if (path == null) {
			return false;
		}
		// Fast path: regular file backend.
		if (new File(path).exists()) {
			return true;
		}
		// SAF probe: only attempt if we actually have a SAF tree configured AND
		// the display path looks like a SAF-reconstructed path.
		if (fileRepository != null && fileRepository.isUsingSaf()) {
			Uri treeUri = fileRepository.getSafTreeUri();
			if (treeUri != null) {
				Uri docUri = FileUtil.reconstructSafDocumentUri(path, treeUri);
				if (docUri != null && safDocumentExists(docUri)) {
					return true;
				}
			}
		}
		return false;
	}

	private boolean safDocumentExists(Uri docUri) {
		if (appContext == null) {
			return false;
		}
		Cursor cursor = null;
		try {
			cursor = appContext.getContentResolver().query(
					docUri,
					new String[] { DocumentsContract.Document.COLUMN_DOCUMENT_ID },
					null, null, null);
			return cursor != null && cursor.moveToFirst();
		} catch (Exception e) {
			Timber.d("SAF existence probe failed for %s: %s", docUri, e.getMessage());
			return false;
		} finally {
			if (cursor != null) {
				try { cursor.close(); } catch (Exception ignored) {}
			}
		}
	}

	public boolean deleteRecord(int id) {
		if (!dataSource.isOpen()) {
			dataSource.open();
		}
		if (!trashDataSource.isOpen()) {
			trashDataSource.open();
		}
		Record recordToDelete = dataSource.getItem(id);
		if (recordToDelete != null) {
			String renamed = fileRepository.markAsTrashRecord(recordToDelete.getPath());
			if (renamed == null) {
				renamed = fileRepository.markAsTrashRecord(recordToDelete.getPath());
				if (renamed != null) {
					recordToDelete.setPath(renamed);
					if (trashDataSource.insertItem(recordToDelete) != null) {
                        return dataSource.deleteItem(id) > 0;
					} else {
						//Restore file name after fail update record in local database.
						if (fileRepository.unmarkTrashRecord(renamed) == null) {
							if (fileRepository.unmarkTrashRecord(renamed) == null) {
								fileRepository.unmarkTrashRecord(renamed);
							}
						}
					}
				}
			} else {
				recordToDelete.setPath(renamed);
				if (trashDataSource.insertItem(recordToDelete) != null) {
                    return dataSource.deleteItem(id) > 0;
				} else {
					//Restore file name after fail update record in local database.
					if (fileRepository.unmarkTrashRecord(renamed) == null) {
						if (fileRepository.unmarkTrashRecord(renamed) == null) {
							fileRepository.unmarkTrashRecord(renamed);
						}
					}
				}
			}
		}
		return false;
	}

	@Override
	public void deleteRecordForever(int id) {
		if (!dataSource.isOpen()) {
			dataSource.open();
		}
		dataSource.deleteItem(id);
	}

	@Override
	public List<Long> getRecordsDurations() {
		if (!dataSource.isOpen()) {
			dataSource.open();
		}
		return dataSource.getRecordsDurations();
	}

	@Override
	public boolean addToBookmarks(int id) {
		if (!dataSource.isOpen()) {
			dataSource.open();
		}
		Record r = dataSource.getItem(id);
		if (r != null) {
			r.setBookmark(true);
			return (dataSource.updateItem(r) > 0);
		} else {
			return false;
		}
	}

	@Override
	public boolean removeFromBookmarks(int id) {
		if (!dataSource.isOpen()) {
			dataSource.open();
		}
		Record r = dataSource.getItem(id);
		if (r != null) {
			r.setBookmark(false);
			return (dataSource.updateItem(r) > 0);
		} else {
			return false;
		}
	}

	@Override
	public List<Record> getBookmarks() {
		if (!dataSource.isOpen()) {
			dataSource.open();
		}
		List<Record> list = new ArrayList<>();
		Cursor c = dataSource.queryLocal("SELECT * FROM " + SQLiteHelper.TABLE_RECORDS +
				" WHERE " + SQLiteHelper.COLUMN_BOOKMARK + " = 1" +
				" ORDER BY " + SQLiteHelper.COLUMN_CREATION_DATE  + " DESC");

		if (c != null && c.moveToFirst()) {
			do {
				Record r = dataSource.recordToItem(c);
//				if (isFileExists(r.getPath())) {
					list.add(r);
//				} else {
//					List<Record> l = new ArrayList<>(1);
//					l.add(r);
//					checkForLostRecords(l);
//				}
			} while (c.moveToNext());
		} else {
			return new ArrayList<>();
		}
		Timber.v("Bookmarks: %s", list.toString());
		return list;
	}

	@Override
	public List<Record> getTrashRecords() {
		if (!trashDataSource.isOpen()) {
			trashDataSource.open();
		}
		return trashDataSource.getAll();
	}

	@Override
	public List<Integer> getTrashRecordsIds() {
		if (!trashDataSource.isOpen()) {
			trashDataSource.open();
		}
		return trashDataSource.getAllItemsIds();
	}

	@Override
	public int getTrashRecordsCount() {
		if (!trashDataSource.isOpen()) {
			trashDataSource.open();
		}
		return trashDataSource.getCount();
	}

	@Override
	public void restoreFromTrash(int id) throws FailedToRestoreRecord {
		if (!trashDataSource.isOpen()) {
			trashDataSource.open();
		}
		Record recordToRestore = trashDataSource.getItem(id);
		if (recordToRestore != null) {
			if (restoreRecord(recordToRestore)) {
				//Try to delete record from trash 3 times
				if (trashDataSource.deleteItem(id) <= 0) {
					if (trashDataSource.deleteItem(id) <= 0) {
						trashDataSource.deleteItem(id);
					}
				}
			} else {
				throw new FailedToRestoreRecord();
			}
		} else {
			throw new FailedToRestoreRecord();
		}
	}

	private Boolean restoreRecord(Record record) {
		String renamed = fileRepository.unmarkTrashRecord(record.getPath());
		if (renamed != null) {
			record.setPath(renamed);
			if (insertRecord(record) != null) {
				return true;
			} else {
				if (fileRepository.markAsTrashRecord(renamed) == null) {
					if (fileRepository.markAsTrashRecord(renamed) == null) {
						fileRepository.markAsTrashRecord(renamed);
					}
				}
			}
		} else {
			renamed = fileRepository.unmarkTrashRecord(record.getPath());
			if (renamed != null) {
				record.setPath(renamed);
				if (insertRecord(record) != null) {
					return true;
				} else {
					if (fileRepository.markAsTrashRecord(renamed) == null) {
						if (fileRepository.markAsTrashRecord(renamed) == null) {
							fileRepository.markAsTrashRecord(renamed);
						}
					}
				}
			}
		}
		return false;
	}

	@Override
	public boolean removeFromTrash(int id) {
		if (!trashDataSource.isOpen()) {
			trashDataSource.open();
		}
		return trashDataSource.deleteItem(id) > 0;
	}

	@Override
	public boolean emptyTrash() {
		if (!trashDataSource.isOpen()) {
			trashDataSource.open();
		}
		try {
			trashDataSource.deleteAll();
			return true;
		} catch (SQLException e) {
			Timber.e(e);
			return false;
		}
	}

	@Override
	public void removeOutdatedTrashRecords() {
		if (!trashDataSource.isOpen()) {
			trashDataSource.open();
		}
		long curTime = new Date().getTime();
		List<Record> list = trashDataSource.getAll();
		for (int i = 0; i < list.size(); i++) {
			if (list.get(i).getRemoved() + AppConstants.RECORD_IN_TRASH_MAX_DURATION < curTime) {
				fileRepository.deleteRecordFile(list.get(i).getPath());
				trashDataSource.deleteItem(list.get(i).getId());
			}
		}
	}

	@Override
	public boolean deleteAllRecords() {
		return false;
//		if (!dataSource.isOpen()) {
//			dataSource.open();
//		}
//		try {
////			dataSource.deleteAll();
//			return true;
//		} catch (SQLException e) {
//			Timber.e(e);
//			return false;
//		}
	}

	private void checkForLostRecords(List<Record> list) {
		List<Record> lost = new ArrayList<>();
		for (int i = 0; i < list.size(); i++) {
			if (!isFileExists(list.get(i).getPath())) {
				lost.add(list.get(i));
			}
		}
		if (onLostRecordsListener != null && !lost.isEmpty()) {
			onLostRecordsListener.onLostRecords(lost);
		}
	}

	@Override
	public void setOnRecordsLostListener(OnRecordsLostListener onLostRecordsListener) {
		this.onLostRecordsListener = onLostRecordsListener;
	}
}
