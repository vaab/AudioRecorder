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

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import com.dimowner.audiorecorder.ARApplication;
import com.dimowner.audiorecorder.ColorMap;
import com.dimowner.audiorecorder.R;
import com.dimowner.audiorecorder.data.FileRepository;
import com.dimowner.audiorecorder.data.Prefs;
import com.dimowner.audiorecorder.data.RecordingTarget;
import com.dimowner.audiorecorder.exception.CantCreateFileException;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import timber.log.Timber;

/**
 * Activity for creating a new text note or viewing an existing one.
 *
 * <p>Two modes (via {@link #EXTRA_MODE}):
 * <ul>
 *     <li>{@link #MODE_NEW} — editable {@link EditText}, "Send" button (disabled when empty),
 *         back-button confirmation if non-empty.</li>
 *     <li>{@link #MODE_VIEW} — read-only, loads file content from {@link #EXTRA_PATH},
 *         hides the Send button, back-button closes silently.</li>
 * </ul>
 *
 * <p>Files are written via {@link FileRepository#createTextNoteTarget(Context, String)} so they
 * land in the SAME folder as audio recordings, honoring SAF on SD card.
 */
public class TextNoteActivity extends Activity {

	public static final String EXTRA_MODE = "extra_mode";
	public static final String EXTRA_PATH = "extra_path";
	/** When true, {@link #finish()} is replaced with {@link #finishAndRemoveTask()} so the
	 *  widget-launched task is destroyed and the user returns to the launcher rather than
	 *  to whatever was previously on top of the app's main task. */
	public static final String EXTRA_FROM_WIDGET = "extra_from_widget";
	public static final int MODE_NEW  = 1;
	public static final int MODE_VIEW = 2;

	private EditText editNote;
	private Button btnSend;
	private ImageButton btnBack;
	private TextView txtTitle;

	private int mode = MODE_NEW;
	private String viewPath; // populated in MODE_VIEW
	private boolean launchedFromWidget = false;
	private ColorMap colorMap;

	public static Intent getNewIntent(Context context) {
		Intent intent = new Intent(context, TextNoteActivity.class);
		intent.putExtra(EXTRA_MODE, MODE_NEW);
		return intent;
	}

	public static Intent getViewIntent(Context context, String path) {
		Intent intent = new Intent(context, TextNoteActivity.class);
		intent.putExtra(EXTRA_MODE, MODE_VIEW);
		intent.putExtra(EXTRA_PATH, path);
		return intent;
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		// Apply the user's selected color theme to match the rest of the app.
		colorMap = ARApplication.getInjector().provideColorMap(getApplicationContext());
		setTheme(colorMap.getAppThemeResource());
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_text_note);

		mode = getIntent().getIntExtra(EXTRA_MODE, MODE_NEW);
		viewPath = getIntent().getStringExtra(EXTRA_PATH);
		launchedFromWidget = getIntent().getBooleanExtra(EXTRA_FROM_WIDGET, false);

		editNote = findViewById(R.id.edit_note);
		btnSend  = findViewById(R.id.btn_send);
		btnBack  = findViewById(R.id.btn_back);
		txtTitle = findViewById(R.id.txt_title);

		btnBack.setOnClickListener(v -> handleBackPressed());

		if (mode == MODE_VIEW) {
			setupViewMode();
		} else {
			setupNewMode();
		}
	}

	private void setupNewMode() {
		txtTitle.setText(R.string.text_note_title_new);
		btnSend.setVisibility(View.VISIBLE);
		btnSend.setEnabled(false);
		btnSend.setOnClickListener(v -> onSendClick());

		// TextWatcher toggles Send button enabled state — disable when content is empty/whitespace-only.
		editNote.addTextChangedListener(new TextWatcher() {
			@Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
			@Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
			@Override
			public void afterTextChanged(Editable s) {
				btnSend.setEnabled(s != null && s.toString().trim().length() > 0);
			}
		});

		editNote.requestFocus();
	}

	private void setupViewMode() {
		txtTitle.setText(R.string.text_note_title_view);
		btnSend.setVisibility(View.GONE);
		// Read-only: disable input, hide keyboard on focus.
		editNote.setFocusable(false);
		editNote.setFocusableInTouchMode(false);
		editNote.setCursorVisible(false);
		editNote.setLongClickable(true); // allow copy
		editNote.setTextIsSelectable(true);

		String content = loadNoteContent(viewPath);
		if (content == null) {
			Toast.makeText(this, R.string.text_note_read_failed, Toast.LENGTH_SHORT).show();
			closeActivity();
			return;
		}
		editNote.setText(content);
	}

	@Override
	public void onBackPressed() {
		handleBackPressed();
	}

	private void handleBackPressed() {
		if (mode == MODE_NEW && hasUnsavedContent()) {
			showDiscardConfirmation();
		} else {
			closeActivity();
		}
	}

	/**
	 * Finish the activity, preferring {@link #finishAndRemoveTask()} when launched from the
	 * home-screen widget so the user returns directly to the launcher instead of falling
	 * back into the app's main task (which could be MainActivity, RecordsActivity, etc.).
	 */
	private void closeActivity() {
		if (launchedFromWidget) {
			finishAndRemoveTask();
		} else {
			finish();
		}
	}

	private boolean hasUnsavedContent() {
		return editNote != null
				&& editNote.getText() != null
				&& editNote.getText().toString().trim().length() > 0;
	}

	private void showDiscardConfirmation() {
		// Use plain AlertDialog (matches Material theme via setTheme above).
		// The app's bespoke AndroidUtils.showDialogYesNo dialog has a Yes/No layout
		// that doesn't fit "Discard" semantics well; standard dialog is cleaner here.
		AlertDialog.Builder builder = new AlertDialog.Builder(this);
		builder.setTitle(R.string.text_note_discard_title);
		builder.setMessage(R.string.text_note_discard_message);
		builder.setPositiveButton(R.string.btn_yes, (dialog, which) -> {
			dialog.dismiss();
			closeActivity();
		});
		builder.setNegativeButton(R.string.btn_no, (dialog, which) -> dialog.dismiss());
		builder.setCancelable(true);
		builder.show();
	}

	private void onSendClick() {
		String text = editNote.getText() == null ? "" : editNote.getText().toString();
		if (text.trim().length() == 0) {
			// Should be unreachable thanks to the TextWatcher guard, but defense-in-depth.
			return;
		}
		FileRepository fileRepository = ARApplication.getInjector().provideFileRepository(getApplicationContext());
		Prefs prefs = ARApplication.getInjector().providePrefs(getApplicationContext());

		String fileName = TextNoteUtils.generateTextNoteName(prefs);
		RecordingTarget target = null;
		ParcelFileDescriptor pfd = null;
		FileOutputStream fos = null;
		try {
			target = fileRepository.createTextNoteTarget(getApplicationContext(), fileName);
			pfd = target.openForWriting(getApplicationContext());
			fos = new FileOutputStream(pfd.getFileDescriptor());
			fos.write(text.getBytes(StandardCharsets.UTF_8));
			fos.flush();
			// On counter-based naming, bump the text-note counter so the next note becomes Note-(N+1).
			prefs.incrementTextNoteCounter();
			Toast.makeText(this, R.string.text_note_sent, Toast.LENGTH_SHORT).show();
			closeActivity();
		} catch (CantCreateFileException | IOException e) {
			Timber.e(e, "Failed to write text note");
			Toast.makeText(this, R.string.text_note_send_failed, Toast.LENGTH_LONG).show();
		} finally {
			if (fos != null) {
				try { fos.close(); } catch (IOException ignored) {}
			}
			if (target != null) {
				target.close();
			}
		}
	}

	/**
	 * Read the contents of a text note file. Path can be either a regular filesystem path
	 * or a SAF document URI string (starts with "content://").
	 *
	 * @return The file contents as a UTF-8 string, or null if reading failed.
	 */
	private String loadNoteContent(String path) {
		if (path == null) return null;
		InputStream in = null;
		try {
			if (path.startsWith("content://")) {
				in = getContentResolver().openInputStream(Uri.parse(path));
			} else {
				in = new FileInputStream(path);
			}
			if (in == null) return null;
			ByteArrayOutputStream buf = new ByteArrayOutputStream();
			byte[] chunk = new byte[4096];
			int n;
			while ((n = in.read(chunk)) != -1) {
				buf.write(chunk, 0, n);
			}
			return buf.toString(StandardCharsets.UTF_8.name());
		} catch (Exception e) {
			Timber.e(e, "Failed to read text note: %s", path);
			return null;
		} finally {
			if (in != null) {
				try { in.close(); } catch (IOException ignored) {}
			}
		}
	}
}
