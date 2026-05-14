/*
 * Copyright 2024 Valentin Lab
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 */

package com.dimowner.audiorecorder.app.textnote;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import com.dimowner.audiorecorder.AppConstants;
import com.dimowner.audiorecorder.app.records.ListItem;
import com.dimowner.audiorecorder.data.FileRepository;
import com.dimowner.audiorecorder.data.Prefs;
import com.dimowner.audiorecorder.util.FileUtil;
import com.dimowner.audiorecorder.util.TimeUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import timber.log.Timber;

/**
 * Utility helpers for the text-note feature.
 * <ul>
 *     <li>{@link #generateTextNoteName(Prefs)} — produce a filename that matches the user's
 *         audio naming convention, with a SEPARATE text-note counter so we don't bump the audio one.</li>
 *     <li>{@link #scanTextNotesInRecordingDir(Context, FileRepository)} — discover existing
 *         {@code .txt} files in the configured recording folder (File or SAF backend) and
 *         return them as synthetic {@link ListItem} rows for the records list.</li>
 * </ul>
 *
 * Text notes live on disk only (no SQLite row) — synthetic IDs are negative to avoid
 * colliding with real DB record ids.
 */
public final class TextNoteUtils {

	public static final String EXTENSION = "txt";
	private static final String NOTE_BASE_NAME = "Note-";
	private static final String DOT_TXT = "." + EXTENSION;

	private TextNoteUtils() {}

	/**
	 * Build a text-note filename (with the {@code .txt} extension) that mirrors the user's
	 * configured audio naming format. For counter-format ({@link AppConstants#NAME_FORMAT_RECORD})
	 * we use a SEPARATE {@code Note-N} sequence; for date formats we reuse the same date helpers
	 * as audio. The caller is expected to call {@link Prefs#incrementTextNoteCounter()} AFTER a
	 * successful file write when the counter format is in use.
	 */
	public static String generateTextNoteName(Prefs prefs) {
		String base;
		switch (prefs.getSettingNamingFormat()) {
			case AppConstants.NAME_FORMAT_DATE:
				base = FileUtil.generateRecordNameDateVariant();
				break;
			case AppConstants.NAME_FORMAT_DATE_US:
				base = FileUtil.generateRecordNameDateUS();
				break;
			case AppConstants.NAME_FORMAT_DATE_ISO8601:
				base = FileUtil.generateRecordNameDateISO8601();
				break;
			case AppConstants.NAME_FORMAT_TIMESTAMP:
				base = FileUtil.generateRecordNameMills();
				break;
			case AppConstants.NAME_FORMAT_RECORD:
			default:
				// Use a separate Note-N counter so audio Record-N is unaffected.
				base = NOTE_BASE_NAME + (prefs.getTextNoteCounter() + 1);
				break;
		}
		return base + DOT_TXT;
	}

	/**
	 * Scan the configured recording folder for {@code .txt} files and convert them to
	 * synthetic {@link ListItem}s suitable for interleaving into the records list.
	 *
	 * <p>Handles both backends:
	 * <ul>
	 *     <li>SAF tree URI → {@code DocumentsContract} children query filtered by {@code text/plain}</li>
	 *     <li>Regular {@link File} directory → {@code listFiles} filtered by {@code .txt} extension</li>
	 * </ul>
	 *
	 * <p>Returned items have:
	 * <ul>
	 *     <li>{@code type} = {@link ListItem#ITEM_TYPE_TEXT_NOTE}</li>
	 *     <li>{@code id} = a negative number derived from the path hash (never collides with DB ids)</li>
	 *     <li>{@code duration} = 0, {@code amps} = null</li>
	 *     <li>{@code format} = {@code "txt"}</li>
	 * </ul>
	 *
	 * <p>Failures are logged and yield an empty list — text notes are a best-effort overlay.
	 */
	public static List<ListItem> scanTextNotesInRecordingDir(Context context, FileRepository fileRepository) {
		List<ListItem> items = new ArrayList<>();
		try {
			if (fileRepository.isUsingSaf()) {
				items.addAll(scanSaf(context, fileRepository));
			} else {
				items.addAll(scanFile(fileRepository));
			}
		} catch (Exception e) {
			Timber.e(e, "Failed to scan for text notes");
		}
		return items;
	}

	private static List<ListItem> scanFile(FileRepository fileRepository) {
		List<ListItem> out = new ArrayList<>();
		File dir = fileRepository.getRecordingDir();
		if (dir == null || !dir.isDirectory()) {
			return out;
		}
		File[] files = dir.listFiles();
		if (files == null) {
			return out;
		}
		for (File f : files) {
			if (f.isFile() && f.getName().toLowerCase().endsWith(DOT_TXT)) {
				String fullName = f.getName();
				String displayName = fullName.substring(0, fullName.length() - DOT_TXT.length());
				long added = f.lastModified();
				long size = f.length();
				out.add(createTextNoteItem(f.getAbsolutePath(), displayName, added, size));
			}
		}
		return out;
	}

	private static List<ListItem> scanSaf(Context context, FileRepository fileRepository) {
		List<ListItem> out = new ArrayList<>();
		Uri treeUri = fileRepository.getSafTreeUri();
		if (treeUri == null) {
			return out;
		}
		ContentResolver resolver = context.getContentResolver();
		String treeDocumentId;
		try {
			treeDocumentId = DocumentsContract.getTreeDocumentId(treeUri);
		} catch (Exception e) {
			Timber.e(e, "Invalid SAF tree URI: %s", treeUri);
			return out;
		}
		Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocumentId);
		String[] projection = new String[] {
				DocumentsContract.Document.COLUMN_DOCUMENT_ID,
				DocumentsContract.Document.COLUMN_DISPLAY_NAME,
				DocumentsContract.Document.COLUMN_MIME_TYPE,
				DocumentsContract.Document.COLUMN_LAST_MODIFIED,
				DocumentsContract.Document.COLUMN_SIZE
		};
		Cursor cursor = null;
		try {
			cursor = resolver.query(childrenUri, projection, null, null, null);
			if (cursor == null) {
				return out;
			}
			while (cursor.moveToNext()) {
				String docId = cursor.getString(0);
				String name = cursor.getString(1);
				String mime = cursor.getString(2);
				long lastModified = cursor.getLong(3);
				long size = cursor.getLong(4);
				if (name == null) continue;
				boolean isText = ("text/plain".equalsIgnoreCase(mime))
						|| name.toLowerCase().endsWith(DOT_TXT);
				if (!isText) continue;
				String displayName = name.toLowerCase().endsWith(DOT_TXT)
						? name.substring(0, name.length() - DOT_TXT.length())
						: name;
				// Store the document URI as the path (TextNoteActivity will detect "content://"
				// prefix to load via ContentResolver).
				Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
				out.add(createTextNoteItem(docUri.toString(), displayName, lastModified, size));
			}
		} catch (Exception e) {
			Timber.e(e, "Failed to query SAF children for text notes");
		} finally {
			if (cursor != null) {
				try { cursor.close(); } catch (Exception ignored) {}
			}
		}
		return out;
	}

	private static ListItem createTextNoteItem(String path, String displayName, long added, long size) {
		// Synthetic id: always negative, derived from the path so the same file always
		// gets the same id (helps with selection/active-item tracking across reloads).
		// Use < -1 (id == -1 is reserved by header/footer/date items).
		long syntheticId = -2L - (Math.abs((long) path.hashCode()));
		long createdMs = added;
		return new ListItem(
				syntheticId,
				ListItem.ITEM_TYPE_TEXT_NOTE,
				displayName,
				EXTENSION,
				/* description */ "",
				/* duration  */ 0L,
				/* size      */ size,
				/* created   */ createdMs,
				/* added     */ added,
				path,
				/* sampleRate   */ 0,
				/* channelCount */ 0,
				/* bitrate      */ 0,
				/* bookmarked   */ false,
				/* amps         */ null
		);
	}

	/** Convert a created/added millisecond timestamp to the same date-time string the
	 *  rest of the app uses for display. */
	@SuppressWarnings("unused")
	public static String formatTimestampForDisplay(long mills) {
		return TimeUtils.formatDateTimeLocale(mills);
	}
}
