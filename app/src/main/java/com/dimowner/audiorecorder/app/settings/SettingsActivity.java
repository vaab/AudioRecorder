/*
 * Copyright 2018 Dmytro Ponomarenko
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.dimowner.audiorecorder.app.settings;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.text.Html;
import android.text.SpannableStringBuilder;
import android.view.View;
import android.text.InputType;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.dimowner.audiorecorder.ARApplication;
import com.dimowner.audiorecorder.AppConstants;
import com.dimowner.audiorecorder.ColorMap;
import com.dimowner.audiorecorder.R;
import com.dimowner.audiorecorder.app.browser.FileBrowserActivity;
import com.dimowner.audiorecorder.app.moverecords.MoveRecordsActivity;
import com.dimowner.audiorecorder.app.trash.TrashActivity;
import com.dimowner.audiorecorder.app.widget.SettingView;
import com.dimowner.audiorecorder.util.AndroidUtils;
import com.dimowner.audiorecorder.util.FileUtil;
import com.dimowner.audiorecorder.util.RippleUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import timber.log.Timber;

public class SettingsActivity extends Activity implements SettingsContract.View, View.OnClickListener {

	private static final int REQUEST_SAF_FOLDER = 1001;
	private static final int REQUEST_CUSTOM_FOLDER = 1002;

	private TextView txtTotalDuration;
	private TextView txtRecordsCount;
	private TextView txtAvailableSpace;
	private TextView txtSizePerMin;
	private TextView txtInformation;
	private TextView txtLocation;
	private TextView txtFileBrowser;
	private TextView btnView;
	private View migratePublicStoragePanel;

	private Switch swKeepScreenOn;
	private Switch swAskToRename;

	private Spinner nameFormatSelector;
	private Spinner storageLocationSpinner;
	private int currentStorageLocation = 0;

	private SettingView formatSetting;
	private SettingView sampleRateSetting;
	private SettingView bitrateSetting;
	private SettingView channelsSetting;
	private Button btnReset;
	private String currentRecordsDir;

	private SettingsContract.UserActionsListener presenter;
	private ColorMap colorMap;
	private ColorMap.OnThemeColorChangeListener onThemeColorChangeListener;

	private String[] formats;
	private String[] formatsKeys;
	private String[] sampleRates;
	private String[] sampleRatesKeys;
	private String[] rates;
	private String[] rateKeys;
	private String[] recChannels;
	private String[] recChannelsKeys;

	public static Intent getStartIntent(Context context) {
		Intent intent = new Intent(context, SettingsActivity.class);
		intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
		return intent;
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		colorMap = ARApplication.getInjector().provideColorMap(getApplicationContext());
		setTheme(colorMap.getAppThemeResource());
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_settings);

		btnView = findViewById(R.id.btnView);

		btnView.setBackground(RippleUtils.createRippleShape(
				ContextCompat.getColor(getApplicationContext(), R.color.white_transparent_80),
				ContextCompat.getColor(getApplicationContext(), R.color.white_transparent_50),
				getApplicationContext().getResources().getDimension(R.dimen.spacing_normal)
		));
		btnView.setOnClickListener(this);
		btnReset = findViewById(R.id.btnReset);
		btnReset.setOnClickListener(this);
		txtSizePerMin = findViewById(R.id.txt_size_per_min);
		txtInformation = findViewById(R.id.txt_information);
		txtLocation = findViewById(R.id.txt_records_location);
		migratePublicStoragePanel = findViewById(R.id.migrate_public_storage_panel);
		migratePublicStoragePanel.setOnClickListener(this);
		txtLocation.setOnClickListener(this);
		findViewById(R.id.btnBack).setOnClickListener(this);
		TextView txtAbout = findViewById(R.id.txtAbout);
		txtAbout.setText(getAboutContent());
		findViewById(R.id.btnTrash).setOnClickListener(this);
		findViewById(R.id.btnRate).setOnClickListener(this);
		findViewById(R.id.btnRequest).setOnClickListener(this);
		txtFileBrowser = findViewById(R.id.btn_file_browser);
		txtFileBrowser.setOnClickListener(this);
		swKeepScreenOn = findViewById(R.id.swKeepScreenOn);
		swAskToRename = findViewById(R.id.swAskToRename);

		txtRecordsCount = findViewById(R.id.txt_records_count);
		txtTotalDuration= findViewById(R.id.txt_total_duration);
		txtAvailableSpace = findViewById(R.id.txt_available_space);

		swKeepScreenOn.setOnCheckedChangeListener((btn, isChecked) -> presenter.keepScreenOn(isChecked));
		swAskToRename.setOnCheckedChangeListener((btn, isChecked) -> presenter.askToRenameAfterRecordingStop(isChecked));

		formatSetting = findViewById(R.id.setting_recording_format);
		formats = getResources().getStringArray(R.array.formats2);
		formatsKeys = new String[] {
				AppConstants.FORMAT_M4A,
				AppConstants.FORMAT_WAV,
				AppConstants.FORMAT_3GP
		};
		formatSetting.setData(formats, formatsKeys);
		formatSetting.setOnChipCheckListener((key, name, checked) -> presenter.setSettingRecordingFormat(key));
		formatSetting.setTitle(R.string.recording_format);
		formatSetting.setOnInfoClickListener(v -> AndroidUtils.showInfoDialog(SettingsActivity.this, R.string.info_format));

		sampleRateSetting = findViewById(R.id.setting_frequency);
		sampleRates = getResources().getStringArray(R.array.sample_rates2);
		sampleRatesKeys = new String[] {
				SettingsMapper.SAMPLE_RATE_8000,
				SettingsMapper.SAMPLE_RATE_16000,
				SettingsMapper.SAMPLE_RATE_22050,
				SettingsMapper.SAMPLE_RATE_32000,
				SettingsMapper.SAMPLE_RATE_44100,
				SettingsMapper.SAMPLE_RATE_48000,
		};
		sampleRateSetting.setData(sampleRates, sampleRatesKeys);
		sampleRateSetting.setOnChipCheckListener((key, name, checked) -> presenter.setSettingSampleRate(SettingsMapper.keyToSampleRate(key)));
		sampleRateSetting.setTitle(R.string.sample_rate);
		sampleRateSetting.setOnInfoClickListener(v -> AndroidUtils.showInfoDialog(SettingsActivity.this, R.string.info_frequency));

		bitrateSetting = findViewById(R.id.setting_bitrate);
		rates = getResources().getStringArray(R.array.bit_rates2);
		rateKeys = new String[] {
//				SettingsMapper.BITRATE_24000,
				SettingsMapper.BITRATE_48000,
				SettingsMapper.BITRATE_96000,
				SettingsMapper.BITRATE_128000,
				SettingsMapper.BITRATE_192000,
				SettingsMapper.BITRATE_256000,
				SettingsMapper.BITRATE_288000,
		};
		bitrateSetting.setData(rates, rateKeys);
		bitrateSetting.setOnChipCheckListener((key, name, checked) -> presenter.setSettingRecordingBitrate(SettingsMapper.keyToBitrate(key)));
		bitrateSetting.setTitle(R.string.bitrate);
		bitrateSetting.setOnInfoClickListener(v -> AndroidUtils.showInfoDialog(SettingsActivity.this, R.string.info_bitrate));

		channelsSetting = findViewById(R.id.setting_channels);
		recChannels = getResources().getStringArray(R.array.channels);
		recChannelsKeys = new String[] {
				SettingsMapper.CHANNEL_COUNT_STEREO,
				SettingsMapper.CHANNEL_COUNT_MONO
		};
		channelsSetting.setData(recChannels, recChannelsKeys);
		channelsSetting.setOnChipCheckListener((key, name, checked) -> presenter.setSettingChannelCount(SettingsMapper.keyToChannelCount(key)));
		channelsSetting.setTitle(R.string.channels);
		channelsSetting.setOnInfoClickListener(v -> AndroidUtils.showInfoDialog(SettingsActivity.this, R.string.info_channels));

		presenter = ARApplication.getInjector().provideSettingsPresenter(getApplicationContext());

		LinearLayout pnlInfo = findViewById(R.id.info_panel);
		pnlInfo.setBackground(
				RippleUtils.createShape(
						ContextCompat.getColor(getApplicationContext(),R.color.white_transparent_88),
						getResources().getDimension(R.dimen.spacing_normal)
				)
		);

		btnReset.setBackground(
				RippleUtils.createShape(
						ContextCompat.getColor(getApplicationContext(),colorMap.getPrimaryColorRes()),
						getResources().getDimension(R.dimen.spacing_normal)
				)
		);
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
			btnReset.setForeground(
					RippleUtils.createRippleMaskShape(
							ContextCompat.getColor(getApplicationContext(), R.color.white_transparent_80),
							getResources().getDimension(R.dimen.spacing_normal)
					)
			);
		}

		initThemeColorSelector();
		initStorageLocationSelector();
		initNameFormatSelector();
	}

	private void initThemeColorSelector() {
		Spinner themeColor = findViewById(R.id.themeColor);
		List<AppSpinnerAdapter.ThemeItem> items = new ArrayList<>();
		String[] values = getResources().getStringArray(R.array.theme_colors2);
		int[] colorRes = colorMap.getColorResources();
		for (int i = 0; i < values.length; i++) {
			items.add(new AppSpinnerAdapter.ThemeItem(values[i], getApplicationContext().getResources().getColor(colorRes[i])));
		}
		AppSpinnerAdapter adapter = new AppSpinnerAdapter(SettingsActivity.this,
				R.layout.list_item_spinner, R.id.txtItem, items, R.drawable.ic_color_lens);
		themeColor.setAdapter(adapter);

		onThemeColorChangeListener = colorKey -> {
			setTheme(colorMap.getAppThemeResource());
			recreate();
		};
		colorMap.addOnThemeColorChangeListener(onThemeColorChangeListener);

		int selected = SettingsMapper.colorKeyToPosition(colorMap.getSelected());
		if (selected != themeColor.getSelectedItemPosition()) {
			themeColor.setSelection(selected);
		}
		themeColor.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
			@Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
				String colorKey = SettingsMapper.positionToColorKey(position);
				colorMap.updateColorMap(colorKey);
				presenter.setSettingThemeColor(colorKey);
			}
			@Override public void onNothingSelected(AdapterView<?> parent) { }
		});
	}

	private void initStorageLocationSelector() {
		storageLocationSpinner = findViewById(R.id.spinnerStorageLocation);

		// On Android 11+ (API >= 30), scoped storage makes the Internal/SD-card/Custom
		// distinction meaningless: every option just funnels through the same SAF picker.
		// Hide the spinner entirely so the user only sees the (now-tappable) records-location
		// row as the single source of truth.  On Android 6-10 (API 23-29) we keep the
		// spinner since direct File access to /sdcard works and choosing between
		// internal / SD card / a custom File path is still meaningful there.
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			storageLocationSpinner.setVisibility(View.GONE);
			return;
		}

		List<AppSpinnerAdapter.ThemeItem> items = new ArrayList<>();

		// Check if SD card is available
		boolean sdCardAvailable = FileUtil.getSecondaryExternalPublicDir(getApplicationContext(), AppConstants.APPLICATION_NAME) != null;

		// Add storage options
		items.add(new AppSpinnerAdapter.ThemeItem(
				getString(R.string.storage_internal),
				getApplicationContext().getResources().getColor(colorMap.getPrimaryColorRes())));

		if (sdCardAvailable) {
			items.add(new AppSpinnerAdapter.ThemeItem(
					getString(R.string.storage_sdcard),
					getApplicationContext().getResources().getColor(colorMap.getPrimaryColorRes())));
		} else {
			items.add(new AppSpinnerAdapter.ThemeItem(
					getString(R.string.storage_sdcard_unavailable),
					getApplicationContext().getResources().getColor(R.color.text_secondary_light)));
		}

		items.add(new AppSpinnerAdapter.ThemeItem(
				getString(R.string.storage_custom),
				getApplicationContext().getResources().getColor(colorMap.getPrimaryColorRes())));

		AppSpinnerAdapter adapter = new AppSpinnerAdapter(SettingsActivity.this,
				R.layout.list_item_spinner, R.id.txtItem, items, R.drawable.ic_folder_open);
		storageLocationSpinner.setAdapter(adapter);

		final boolean sdAvailable = sdCardAvailable;
		storageLocationSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
			@Override
			public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
				// Prevent triggering on initial load
				if (position == currentStorageLocation) {
					return;
				}

				// Handle SD card unavailable case
				if (position == 1 && !sdAvailable) {
					storageLocationSpinner.setSelection(currentStorageLocation);
					showError(R.string.storage_sdcard_unavailable);
					return;
				}

				// All three storage modes go through SAF on Android 11+ (scoped storage
				// blocks direct File access to public folders even with legacy storage
				// opt-in).  Each mode just labels the SAF tree URI differently for the
				// user; the routing is identical.  Differences:
				//   position 0 = "Internal" → SAF picker starts in internal storage
				//   position 1 = "SD card" → SAF picker (user navigates to SD card)
				//   position 2 = "Custom"  → SAF picker, free-form
				//
				// pendingStorageLocation captures what the spinner suggests so onActivityResult
				// can record the user's intent if SAF succeeds.
				pendingStorageLocation = position;
				launchSafFolderPickerForPosition(position);
			}

			@Override
			public void onNothingSelected(AdapterView<?> parent) { }
		});
	}

	/** Tracks the spinner choice the user is currently committing to via SAF picker, so
	 *  {@link #onActivityResult} can persist it once the picker returns. */
	private int pendingStorageLocation = -1;

	private void launchSafFolderPickerForPosition(int position) {
		Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
		intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
				| Intent.FLAG_GRANT_WRITE_URI_PERMISSION
				| Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
		try {
			startActivityForResult(intent, REQUEST_SAF_FOLDER);
		} catch (ActivityNotFoundException e) {
			Timber.e(e, "No activity found for SAF folder picker");
			showError(R.string.error_saf_not_available);
			storageLocationSpinner.setSelection(currentStorageLocation);
			pendingStorageLocation = -1;
		}
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
		super.onActivityResult(requestCode, resultCode, data);

		if (requestCode == REQUEST_SAF_FOLDER) {
			handleSafFolderResult(resultCode, data, pendingStorageLocation);
			pendingStorageLocation = -1;
		} else if (requestCode == REQUEST_CUSTOM_FOLDER) {
			// "Change directory" button (visible only in Custom mode) — preserve the
			// current Custom mode rather than flipping to SDCARD as the old code did.
			handleSafFolderResult(resultCode, data, 2);
		}
	}

	/**
	 * Common handler for both spinner-driven and "Change directory" SAF picker results.
	 * On success: take persistable permission, set the SAF tree URI in prefs, then set
	 * storage_location to the user-intended position (NOT hard-coded to SDCARD as before).
	 *
	 * @param targetLocation 0=Internal, 1=SDCARD, 2=Custom — preserved from spinner intent
	 */
	private void handleSafFolderResult(int resultCode, Intent data, int targetLocation) {
		if (resultCode != RESULT_OK || data == null) {
			storageLocationSpinner.setSelection(currentStorageLocation);
			return;
		}
		Uri treeUri = data.getData();
		if (treeUri == null) {
			storageLocationSpinner.setSelection(currentStorageLocation);
			return;
		}
		final int takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION
				| Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
		try {
			getContentResolver().takePersistableUriPermission(treeUri, takeFlags);
			presenter.setSafTreeUri(getApplicationContext(), treeUri.toString());
			if (targetLocation >= 0 && targetLocation <= 2) {
				currentStorageLocation = targetLocation;
				presenter.setStorageLocation(getApplicationContext(), targetLocation);
				updateCustomDirVisibility(targetLocation);
				storageLocationSpinner.setSelection(targetLocation);
			}
			Timber.d("SAF folder selected: %s (location=%d)", treeUri, targetLocation);
		} catch (SecurityException e) {
			Timber.e(e, "Failed to take persistable URI permission");
			showError(R.string.error_saf_no_write_permission);
			storageLocationSpinner.setSelection(currentStorageLocation);
		}
	}

	private void updateCustomDirVisibility(int storageLocation) {
		// No-op since the redundant "Change recordings directory" button was removed.
		// The tappable records-location row now is the only way to change the folder.
	}

	private void initNameFormatSelector() {
		nameFormatSelector = findViewById(R.id.name_format);
		List<AppSpinnerAdapter.ThemeItem> items = new ArrayList<>();
		String[] values = new String[5];
		values[0] = getResources().getString(R.string.naming) + " " + FileUtil.generateRecordNameCounted(1) + ".m4a";
		values[1] = getResources().getString(R.string.naming) + " " + FileUtil.generateRecordNameDateVariant() + ".m4a";
		values[2] = getResources().getString(R.string.naming) + " " + FileUtil.generateRecordNameDateUS() + ".m4a";
		values[3] = getResources().getString(R.string.naming) + " " + FileUtil.generateRecordNameDateISO8601() + ".m4a";
		values[4] = getResources().getString(R.string.naming) + " " + FileUtil.generateRecordNameMills() + ".m4a";
		for (String value : values) {
			items.add(new AppSpinnerAdapter.ThemeItem(value,
					getApplicationContext().getResources().getColor(colorMap.getPrimaryColorRes())));
		}
		AppSpinnerAdapter adapter = new AppSpinnerAdapter(SettingsActivity.this,
				R.layout.list_item_spinner, R.id.txtItem, items, R.drawable.ic_title);
		nameFormatSelector.setAdapter(adapter);

		nameFormatSelector.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
			@Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
				presenter.setSettingNamingFormat(SettingsMapper.positionToNamingFormat(position));
			}
			@Override public void onNothingSelected(AdapterView<?> parent) { }
		});
	}

	@Override
	protected void onStart() {
		super.onStart();
		presenter.bindView(this);
		presenter.loadSettings();
	}

	@Override
	protected void onStop() {
		super.onStop();
		if (presenter != null) {
			presenter.unbindView();
		}
	}

	@Override
	protected void onDestroy() {
		super.onDestroy();
		colorMap.removeOnThemeColorChangeListener(onThemeColorChangeListener);
	}

	@SuppressLint("UnsafeOptInUsageWarning")
	@Override
	public void onClick(View v) {
		int id = v.getId();
		if (id == R.id.btnBack) {
			ARApplication.getInjector().releaseSettingsPresenter();
			finish();
		} else if (id == R.id.migrate_public_storage_panel || id == R.id.btnView) {
			startActivity(MoveRecordsActivity.Companion.getStartIntent(getApplicationContext(), true));
		} else if (id == R.id.btnTrash) {
			startActivity(TrashActivity.getStartIntent(getApplicationContext()));
		} else if (id == R.id.txt_records_location) {
			showChangeRecordsDirDialog();
	} else if (id == R.id.btn_file_browser) {
		// File Browser uses File-based enumeration which is broken on Android 11+ scoped
		// storage (it shows an empty list pointing at the app-private legacy path while
		// the actual recordings live in a SAF folder).  On 11+, open the SAF folder in
		// the system file manager instead — that's what the user actually wants ("show
		// me my files").
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			openSafFolderInSystemBrowser();
		} else {
			startActivity(FileBrowserActivity.getStartIntent(getApplicationContext()));
		}
	} else if (id == R.id.btnRate) {
		rateApp();
	} else if (id == R.id.btnReset) {
		presenter.resetSettings();
		presenter.loadSettings();
		} else if (id == R.id.btnRequest) {
			requestFeature();
		}
	}

	@Override
	public void onBackPressed() {
		super.onBackPressed();
		ARApplication.getInjector().releaseSettingsPresenter();
	}

	public void rateApp() {
		try {
			Intent rateIntent = rateIntentForUrl("market://details");
			startActivity(rateIntent);
		} catch (ActivityNotFoundException e) {
			Intent rateIntent = rateIntentForUrl("https://play.google.com/store/apps/details");
			startActivity(rateIntent);
		}
	}

	private void requestFeature() {
		Intent i = new Intent(Intent.ACTION_SEND);
		i.setType("message/rfc822");
		i.putExtra(Intent.EXTRA_EMAIL, new String[]{AppConstants.REQUESTS_RECEIVER});
		i.putExtra(Intent.EXTRA_SUBJECT,
				"[" + getResources().getString(R.string.app_name)
						+ "] " + AndroidUtils.getAppVersion(getApplicationContext())
						+ " - " + getResources().getString(R.string.request)
		);
		try {
			Intent chooser = Intent.createChooser(i, getResources().getString(R.string.send_email));
			chooser.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
			startActivity(chooser);
		} catch (android.content.ActivityNotFoundException ex) {
			showError(R.string.email_clients_not_found);
		}
	}

	private Intent rateIntentForUrl(String url) {
		Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(String.format("%s?id=%s", url, getApplicationContext().getPackageName())));
		int flags = Intent.FLAG_ACTIVITY_NO_HISTORY | Intent.FLAG_ACTIVITY_MULTIPLE_TASK;
			flags |= Intent.FLAG_ACTIVITY_NEW_DOCUMENT;
		intent.addFlags(flags);
		return intent;
	}

	public SpannableStringBuilder getAboutContent() {
		// Build the about body view and append the link to see OSS licenses
		SpannableStringBuilder aboutBody = new SpannableStringBuilder();
		aboutBody.append(Html.fromHtml(getString(R.string.about_body, AndroidUtils.getAppVersion(getApplicationContext()))));
		return aboutBody;
	}

	private void showChangeRecordsDirDialog() {
		launchCustomFolderPicker();
	}

	/**
	 * Open the SAF folder in the system file manager (Files / Documents UI). Falls back
	 * to launching the SAF picker if the system can't service ACTION_VIEW on a tree URI.
	 *
	 * <p>This is the user-friendly "browse my recordings on disk" equivalent for
	 * Android 11+ where the legacy in-app FileBrowserActivity can't enumerate files
	 * stored via SAF.
	 */
	private void openSafFolderInSystemBrowser() {
		String uriString = ARApplication.getInjector().providePrefs(getApplicationContext()).getSafTreeUri();
		if (uriString == null) {
			// No SAF folder configured — fall back to launching the picker so the user
			// can pick one.  Tapping txt_records_location does the same thing.
			launchCustomFolderPicker();
			return;
		}
		Uri treeUri = Uri.parse(uriString);
		// Convert the tree URI to a documents-UI-openable URI by reformatting it.
		// On most launchers, ACTION_VIEW on a tree URI opens it in the system Files app.
		Uri documentsUri = DocumentsContract.buildDocumentUriUsingTree(
				treeUri, DocumentsContract.getTreeDocumentId(treeUri));
		Intent intent = new Intent(Intent.ACTION_VIEW);
		intent.setDataAndType(documentsUri, "vnd.android.document/directory");
		intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
				| Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
		try {
			startActivity(intent);
		} catch (ActivityNotFoundException e) {
			Timber.w(e, "No app can view SAF folder URI; falling back to picker");
			// As a last resort, re-open the SAF picker so the user can at least confirm
			// or change the folder.
			launchCustomFolderPicker();
		}
	}

	private void launchCustomFolderPicker() {
		Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
		intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
				| Intent.FLAG_GRANT_WRITE_URI_PERMISSION
				| Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);

		try {
			startActivityForResult(intent, REQUEST_CUSTOM_FOLDER);
		} catch (ActivityNotFoundException e) {
			Timber.e(e, "No activity found for folder picker");
			showError(R.string.error_saf_not_available);
		}
	}

	@Override
	public void showStorageLocation(int location) {
		currentStorageLocation = location;
		// Only attempt to set the spinner selection when the spinner is visible (i.e. on
		// pre-Android-11 builds). On API >= 30 the spinner is GONE and has no adapter,
		// so setSelection() would throw.
		if (storageLocationSpinner != null
				&& storageLocationSpinner.getVisibility() == View.VISIBLE
				&& storageLocationSpinner.getAdapter() != null
				&& storageLocationSpinner.getSelectedItemPosition() != location) {
			storageLocationSpinner.setSelection(location);
		}
		updateCustomDirVisibility(location);
	}

	@Override
	public void showStoreInPublicDir(boolean b) {
		// Legacy method - now handled by showStorageLocation
	}

	@Override
	public void showDirectorySetting(boolean b) {
		// Legacy method - storage settings now always visible
	}

	@Override
	public void showMigratePublicStorage(boolean b) {
		migratePublicStoragePanel.setVisibility(b ? View.VISIBLE : View.GONE);
	}

	@Override
	public void showKeepScreenOn(boolean b) {
		swKeepScreenOn.setChecked(b);
	}

	@Override
	public void showChannelCount(int count) {
		channelsSetting.setSelected(SettingsMapper.channelCountToKey(count));
	}

	@Override
	public void showAskToRenameAfterRecordingStop(boolean b) {
		swAskToRename.setChecked(b);
	}

	@Override
	public void showRecordingBitrate(int bitrate) {
		bitrateSetting.setSelected(SettingsMapper.bitrateToKey(bitrate));
	}

	@Override
	public void showRecordingSampleRate(int rate) {
		sampleRateSetting.setSelected(SettingsMapper.sampleRateToKey(rate));
	}

	@Override
	public void showRecordingFormat(String formatKey) {
		formatSetting.setSelected(formatKey);
	}

	@Override
	public void showNamingFormat(String namingKey) {
		nameFormatSelector.setSelection(SettingsMapper.namingFormatToPosition(namingKey));
	}

	@Override
	public void showAllRecordsDeleted() {
		Toast.makeText(getApplicationContext(), R.string.all_records_deleted, Toast.LENGTH_LONG).show();
	}

	@Override
	public void showFailDeleteAllRecords() {
		Toast.makeText(getApplicationContext(), R.string.failed_to_delete_all_records, Toast.LENGTH_LONG).show();
	}

	@Override
	public void showTotalRecordsDuration(String duration) {
		txtTotalDuration.setText(getResources().getString(R.string.total_duration, duration));
	}

	@Override
	public void showRecordsCount(int count) {
		txtRecordsCount.setText(getResources().getString(R.string.total_record_count, count));
	}

	@Override
	public void showAvailableSpace(String space) {
		txtAvailableSpace.setText(getResources().getString(R.string.available_space, space));
	}

	@Override
	public void showBitrateSelector() {
		bitrateSetting.setVisibility(View.VISIBLE);
	}

	@Override
	public void hideBitrateSelector() {
		bitrateSetting.setVisibility(View.GONE);
	}

	@Override
	public void showDialogPublicDirInfo() {
		AndroidUtils.showInfoDialog(this, R.string.public_dir_warning);
	}

	@Override
	public void showDialogPrivateDirInfo() {
		AndroidUtils.showInfoDialog(this, R.string.private_dir_warning);
	}

	@Override
	public void updateRecordingInfo(String format) {
		String[] sampleRates = new String[] {
				sampleRatesKeys[2],
				sampleRatesKeys[3],
				sampleRatesKeys[4],
				sampleRatesKeys[5]
		};
		if (format.equals(AppConstants.FORMAT_3GP)) {
			sampleRateSetting.removeChip(sampleRates);
			if (sampleRateSetting.getSelected() == null) {
				sampleRateSetting.setSelected(sampleRatesKeys[1]);
				presenter.setSettingSampleRate(SettingsMapper.keyToSampleRate(sampleRatesKeys[1]));
			}
		} else {
			String[] values = new String[] {
					this.sampleRates[2],
					this.sampleRates[3],
					this.sampleRates[4],
					this.sampleRates[5]
			};
			sampleRateSetting.addChip(sampleRates, values);
		}

		if (format.equals(AppConstants.FORMAT_3GP)) {
			channelsSetting.removeChip(new String[] {SettingsMapper.CHANNEL_COUNT_STEREO});
			channelsSetting.setSelected(SettingsMapper.CHANNEL_COUNT_MONO);
		} else {
			channelsSetting.addChip(new String[] {SettingsMapper.CHANNEL_COUNT_STEREO}, new String[] {getString(R.string.stereo)});
		}
	}

	@Override
	public void showSizePerMin(String size) {
		txtSizePerMin.setText(getString(R.string.size_per_min, size));
	}

	@Override
	public void showInformation(String info) {
		txtInformation.setText(info);
	}

	@Override
	public void showRecordsLocation(String location) {
		currentRecordsDir = location;
		txtLocation.setVisibility(View.VISIBLE);
		txtLocation.setText(getString(R.string.records_folder_row, location));
	}

	@Override
	public void hideRecordsLocation() {
		currentRecordsDir = null;
		txtLocation.setText("");
		txtLocation.setVisibility(View.GONE);
	}

	@Override
	public void showSdCardStorage(boolean available, boolean checked, String location) {
		// Legacy method - SD card option is now in the storage location spinner
	}

	@Override
	public void hideSdCardStorage() {
		// Legacy method - SD card option is now in the storage location spinner
	}

	@Override
	public void openRecordsLocation(File file) {
		Intent intent = new Intent(Intent.ACTION_VIEW);
		Uri fileUri = FileProvider.getUriForFile(
				getApplicationContext(),
				getApplicationContext().getPackageName() + ".app_file_provider",
				file
		);
		intent.setDataAndType(fileUri, DocumentsContract.Document.MIME_TYPE_DIR);
		intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
		try {
			startActivity(intent);
		} catch (ActivityNotFoundException e) {
			Timber.e(e);
		}
	}

	@Override
	public void enableAudioSettings() {
		btnReset.setEnabled(true);
		formatSetting.setEnabled(true);
		sampleRateSetting.setEnabled(true);
		bitrateSetting.setEnabled(true);
		channelsSetting.setEnabled(true);
	}

	@Override
	public void disableAudioSettings() {
		btnReset.setEnabled(false);
		formatSetting.setEnabled(false);
		sampleRateSetting.setEnabled(false);
		bitrateSetting.setEnabled(false);
		channelsSetting.setEnabled(false);
	}

	@Override
	public void showProgress() {
//		TODO: showProgress
	}

	@Override
	public void hideProgress() {
//		TODO: hideProgress
	}

	@Override
	public void showError(String message) {
		Toast.makeText(getApplicationContext(), message, Toast.LENGTH_LONG).show();
	}

	@Override
	public void showError(int resId) {
		Toast.makeText(getApplicationContext(), resId, Toast.LENGTH_LONG).show();
	}

	@Override
	public void showMessage(int resId) {
		Toast.makeText(getApplicationContext(), resId, Toast.LENGTH_LONG).show();
	}
}
