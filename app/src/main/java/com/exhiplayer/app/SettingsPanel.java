package com.exhiplayer.app;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import androidx.core.view.ViewCompat;

import static com.exhiplayer.app.Ui.MATCH;
import static com.exhiplayer.app.Ui.WRAP;

final class SettingsPanel extends LinearLayout {
    private final boolean television;
    private final TextView host;
    private final TextView port;
    private final TextView username;
    private final TextView password;
    private final TextView directory;
    private final Spinner encoding;
    private final Spinner repeat;
    private final Spinner order;
    private final Switch autoplay;
    private final Switch startupSync;
    private final Switch stayAwake;
    private final Switch periodicSync;
    private final TextView syncMinutes;
    private final int savedSyncMinutes;
    private final TextView status;
    private final TextView cleanupStatus;
    private Settings.Source selectedSource;
    final Button browse;
    final Button clearVideos;
    final Button save;
    final Button back;

    SettingsPanel(Context context, Settings.Config config, boolean television,
                  boolean savedLoginAvailable, Runnable goBack) {
        super(context);
        this.television = television;
        setOrientation(VERTICAL);
        setBackgroundColor(Ui.PAGE);
        if (!television) setFocusableInTouchMode(true);

        int horizontal = television ? Math.max(24, getResources().getConfiguration().screenWidthDp / 20) : 18;
        int vertical = television ? Math.max(14, getResources().getConfiguration().screenHeightDp / 20) : 10;
        LinearLayout header = Ui.row(context);
        Ui.vPadding(header, horizontal, vertical, 10);
        back = Ui.button(context, R.string.back, false);
        back.setOnClickListener(view -> goBack.run());
        header.addView(back, WRAP, WRAP);
        Ui.gap(header, 14);
        header.addView(Ui.text(context, context.getText(R.string.settings), 23, Ui.TITLE, true));
        addView(header, MATCH, WRAP);

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        LinearLayout content = television ? Ui.row(context) : Ui.column(context);
        content.setGravity(Gravity.TOP);
        Ui.vPadding(content, horizontal, 2, 16);
        scroll.addView(content, MATCH, WRAP);
        addView(scroll, new LayoutParams(MATCH, 0, 1));

        LinearLayout connection = content;
        LinearLayout playbackAndSync = content;
        if (television) {
            connection = Ui.column(context);
            playbackAndSync = Ui.column(context);
            content.addView(connection, new LayoutParams(0, WRAP, 1.15f));
            Ui.gap(content, 18);
            content.addView(playbackAndSync, new LayoutParams(0, WRAP, 1));
        }
        LinearLayout ftp = section(connection, R.string.ftp_settings);
        Settings.Source source = config.source();
        if (savedLoginAvailable && source.configured()) selectedSource = source;
        LinearLayout address = Ui.row(context);
        LinearLayout hostCell = Ui.column(context);
        LinearLayout portCell = Ui.column(context);
        address.addView(hostCell, new LayoutParams(0, WRAP, 1));
        Ui.gap(address, 12);
        address.addView(portCell, Ui.dp(context, 87), WRAP);
        ftp.addView(address, MATCH, WRAP);
        host = input(hostCell, R.string.ftp_host, R.string.ftp_host_hint, source.host(),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        port = input(portCell, R.string.ftp_port, 0, Integer.toString(source.port()),
                InputType.TYPE_CLASS_NUMBER);
        LinearLayout credentials = Ui.row(context);
        LinearLayout userCell = Ui.column(context);
        LinearLayout passwordCell = Ui.column(context);
        credentials.addView(userCell, new LayoutParams(0, WRAP, 1));
        Ui.gap(credentials, 12);
        credentials.addView(passwordCell, new LayoutParams(0, WRAP, 1));
        ftp.addView(credentials, MATCH, WRAP);
        username = input(userCell, R.string.ftp_user, R.string.ftp_user_hint,
                "anonymous".equals(source.username()) ? "" : source.username(), InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        password = input(passwordCell, R.string.ftp_password, 0, source.password(),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        encoding = spinner(ftp, R.string.ftp_encoding, R.array.ftp_encodings,
                "GB18030".equals(source.encoding()) ? 1 : 0);
        label(ftp, R.string.ftp_directory);
        directory = Ui.text(context, "", 16, Ui.TITLE, false);
        directory.setMaxLines(2);
        directory.setEllipsize(TextUtils.TruncateAt.END);
        ftp.addView(directory, MATCH, WRAP);
        Ui.gap(ftp, 12);
        browse = Ui.button(context, R.string.ftp_login_and_browse, false);
        ftp.addView(browse, WRAP, WRAP);
        status = Ui.text(context, "", 13, Ui.MUTED, false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setVisibility(GONE);
        ftp.addView(status, MATCH, WRAP);
        watchLoginEdits();
        updateDirectory();

        if (!television) Ui.gap(playbackAndSync, 14);
        LinearLayout playback = section(playbackAndSync, R.string.loop_settings);
        repeat = spinner(playback, R.string.loop_mode, R.array.repeat_modes, config.repeat().ordinal());
        order = spinner(playback, R.string.play_order, R.array.play_orders, config.order().ordinal());
        autoplay = toggle(playback, R.string.autoplay, config.autoPlay());
        stayAwake = toggle(playback, R.string.stay_awake, config.stayAwake());

        Ui.gap(playbackAndSync, 14);
        LinearLayout sync = section(playbackAndSync, R.string.sync_settings);
        startupSync = toggle(sync, R.string.startup_sync, config.startupSync());
        periodicSync = toggle(sync, R.string.periodic_sync, config.periodicSync());
        savedSyncMinutes = config.syncMinutes();
        syncMinutes = input(sync, R.string.sync_minutes, 0, Integer.toString(savedSyncMinutes),
                InputType.TYPE_CLASS_NUMBER);
        syncMinutes.setEnabled(periodicSync.isChecked());
        periodicSync.setOnCheckedChangeListener((button, enabled) -> {
            syncMinutes.setEnabled(enabled);
            if (!enabled) syncMinutes.setError(null);
        });
        Ui.gap(sync, 10);
        sync.addView(Ui.text(context, context.getText(R.string.periodic_sync_note), 13, Ui.MUTED, false));
        Ui.gap(sync, 12);
        clearVideos = Ui.button(context, R.string.clear_local_videos, false);
        sync.addView(clearVideos, WRAP, WRAP);
        cleanupStatus = Ui.text(context, "", 13, Ui.MUTED, false);
        cleanupStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        cleanupStatus.setVisibility(GONE);
        Ui.vPadding(cleanupStatus, 0, 8, 0);
        sync.addView(cleanupStatus, MATCH, WRAP);

        LinearLayout footer = Ui.row(context);
        Ui.vPadding(footer, horizontal, 4, television ? vertical : 12);
        save = Ui.button(context, R.string.save, true);
        footer.addView(save, MATCH, WRAP);
        addView(footer, MATCH, WRAP);
        if (television) {
            for (Button button : new Button[] {back, browse, clearVideos, save}) {
                button.setId(View.generateViewId());
                button.setFocusable(true);
                button.setTextSize(16);
                Ui.showRemoteFocus(button, 12);
            }
            back.setNextFocusDownId(host.getId());
            host.setNextFocusRightId(port.getId());
            port.setNextFocusLeftId(host.getId());
            username.setNextFocusRightId(password.getId());
            password.setNextFocusLeftId(username.getId());
            // ScrollView consumes arrow navigation before the window can reach the fixed footer.
            browse.setOnKeyListener((view, key, event) -> focusBelow(save, key, event));
            syncMinutes.setOnKeyListener((view, key, event) -> focusBelow(clearVideos, key, event));
            periodicSync.setOnKeyListener((view, key, event) ->
                    !periodicSync.isChecked() && focusBelow(clearVideos, key, event));
            clearVideos.setOnKeyListener((view, key, event) -> focusBelow(save, key, event));
        } else {
            requestFocus();
        }
    }

    private boolean focusBelow(View target, int key, KeyEvent event) {
        if (key != KeyEvent.KEYCODE_DPAD_DOWN) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN) target.requestFocus();
        return true;
    }

    Settings.Config read() {
        Settings.Source login = readLogin(true);
        if (login == null) return null;
        if (!hasDirectory(login)) {
            if (television) browse.requestFocus();
            showStatus(getContext().getString(R.string.ftp_select_directory_required), true);
            return null;
        }
        int minutes = savedSyncMinutes;
        if (periodicSync.isChecked()) {
            try {
                minutes = Integer.parseInt(syncMinutes.getText().toString().trim());
            } catch (NumberFormatException exception) {
                return invalid(syncMinutes, R.string.sync_minutes_invalid, true);
            }
            if (minutes < 1 || minutes > Settings.MAX_SYNC_MINUTES) {
                return invalid(syncMinutes, R.string.sync_minutes_invalid, true);
            }
        }
        return new Settings.Config(selectedSource, Settings.Repeat.values()[repeat.getSelectedItemPosition()],
                Settings.Order.values()[order.getSelectedItemPosition()], autoplay.isChecked(),
                startupSync.isChecked(), stayAwake.isChecked(), periodicSync.isChecked(), minutes);
    }

    Settings.Source readLogin() {
        return readLogin(true);
    }

    private Settings.Source readLogin(boolean validation) {
        String hostname = host.getText().toString().trim();
        if (hostname.startsWith("[") && hostname.endsWith("]")) {
            hostname = hostname.substring(1, hostname.length() - 1);
        }
        if (hostname.isEmpty() || hasControlCharacters(hostname) || hostname.matches(".*\\s.*")
                || hostname.contains("/") || hostname.contains("\\") || hostname.contains("@")
                || (hostname.indexOf(':') >= 0 && hostname.indexOf(':') == hostname.lastIndexOf(':'))) {
            return invalid(host, R.string.host_invalid, validation);
        }
        int number;
        try {
            number = Integer.parseInt(port.getText().toString().trim());
        } catch (NumberFormatException exception) {
            return invalid(port, R.string.port_invalid, validation);
        }
        if (number < 1 || number > 65535) return invalid(port, R.string.port_invalid, validation);
        String user = username.getText().toString().trim();
        String pass = password.getText().toString();
        if (hasControlCharacters(user)) return invalid(username, R.string.ftp_field_invalid, validation);
        if (hasControlCharacters(pass)) return invalid(password, R.string.ftp_field_invalid, validation);
        return new Settings.Source(hostname, number, user.isEmpty() ? "anonymous" : user,
                pass, "", encoding.getSelectedItemPosition() == 1 ? "GB18030" : "UTF-8");
    }

    void selectDirectory(Settings.Source source) {
        selectedSource = source;
        updateDirectory();
    }

    private boolean hasDirectory(Settings.Source login) {
        return selectedSource != null && selectedSource.withDirectory("").equals(login);
    }

    private void updateDirectory() {
        directory.setText(hasDirectory(readLogin(false)) ? selectedSource.directory()
                : getContext().getText(R.string.ftp_directory_unselected));
    }

    private void watchLoginEdits() {
        TextWatcher watcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) { updateDirectory(); }
        };
        host.addTextChangedListener(watcher);
        port.addTextChangedListener(watcher);
        username.addTextChangedListener(watcher);
        password.addTextChangedListener(watcher);
        encoding.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                updateDirectory();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    void showStatus(String message, boolean error) {
        status.setText(message);
        status.setTextColor(error ? Ui.ERROR : Ui.MUTED);
        status.setVisibility(message.isEmpty() ? GONE : VISIBLE);
        Ui.vPadding(status, 0, 8, 0);
        if (television && !message.isEmpty() && browse.hasFocus()) {
            status.post(() -> status.requestRectangleOnScreen(
                    new Rect(0, 0, status.getWidth(), status.getHeight())));
        }
    }

    void showCleanupStatus(String message, boolean error) {
        cleanupStatus.setText(message);
        cleanupStatus.setTextColor(error ? Ui.ERROR : Ui.MUTED);
        cleanupStatus.setVisibility(VISIBLE);
        if (television && clearVideos.hasFocus()) {
            cleanupStatus.post(() -> cleanupStatus.requestRectangleOnScreen(
                    new Rect(0, 0, cleanupStatus.getWidth(), cleanupStatus.getHeight())));
        }
    }

    void setCleanupEnabled(boolean enabled) {
        if (television) {
            clearVideos.setClickable(enabled);
            clearVideos.setAlpha(enabled ? 1 : 0.55f);
        } else {
            clearVideos.setEnabled(enabled);
        }
    }

    void setBusy(boolean busy) {
        if (television) {
            browse.setClickable(!busy);
            save.setClickable(!busy);
            browse.setAlpha(busy ? 0.55f : 1);
            save.setAlpha(busy ? 0.55f : 1);
        } else {
            browse.setEnabled(!busy);
            save.setEnabled(!busy);
        }
    }

    private LinearLayout section(LinearLayout parent, int heading) {
        Context context = getContext();
        LinearLayout section = Ui.column(context);
        section.setBackground(Ui.box(context, Ui.CARD, Ui.OUTLINE, 16));
        Ui.padding(section, 14, 14);
        TextView title = Ui.text(context, context.getText(heading), 18, Ui.TITLE, true);
        ViewCompat.setAccessibilityHeading(title, true);
        section.addView(title, MATCH, WRAP);
        parent.addView(section, MATCH, WRAP);
        return section;
    }

    private TextView label(LinearLayout parent, int label) {
        Ui.gap(parent, 11);
        TextView text = Ui.text(getContext(), getContext().getText(label), 13, Ui.MUTED, true);
        parent.addView(text, MATCH, WRAP);
        Ui.gap(parent, 4);
        return text;
    }

    private TextView input(LinearLayout parent, int label, int hint, String value, int type) {
        TextView caption = label(parent, label);
        Context context = getContext();
        TextView edit = television ? new TextView(context) : new EditText(context);
        edit.setId(View.generateViewId());
        caption.setLabelFor(edit.getId());
        edit.setTextSize(16);
        edit.setTextColor(Ui.TITLE);
        edit.setHintTextColor(Ui.MUTED);
        edit.setSingleLine(true);
        if (television) {
            edit.setGravity(Gravity.CENTER_VERTICAL);
            edit.setEllipsize(TextUtils.TruncateAt.END);
            boolean secret = (type & InputType.TYPE_MASK_VARIATION) == InputType.TYPE_TEXT_VARIATION_PASSWORD;
            if (secret) edit.setTransformationMethod(PasswordTransformationMethod.getInstance());
            edit.setFocusable(true);
            edit.setOnClickListener(view -> editWithRemote(edit, label, hint, type));
            Ui.showRemoteFocus(edit, 9);
        } else {
            edit.setInputType(type);
        }
        edit.setText(value);
        if (hint != 0) edit.setHint(hint);
        edit.setBackground(Ui.box(context, Ui.FIELD, Ui.OUTLINE, 9));
        Ui.padding(edit, 11, 0);
        parent.addView(edit, MATCH, Ui.dp(context, 48));
        return edit;
    }

    private void editWithRemote(TextView value, int label, int hint, int type) {
        Context context = getContext();
        LinearLayout content = Ui.column(context);
        Ui.vPadding(content, 24, 6, 0);
        EditText editor = new EditText(context);
        editor.setSingleLine(true);
        editor.setInputType(type);
        editor.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        editor.setText(value.getText());
        editor.setSelectAllOnFocus(true);
        if (hint != 0) editor.setHint(hint);
        content.addView(editor, MATCH, WRAP);

        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(label)
                .setView(content)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.confirm, (window, action) -> setRemoteValue(value, editor))
                .create();
        editor.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            setRemoteValue(value, editor);
            dialog.dismiss();
            return true;
        });
        dialog.setOnShowListener(window -> {
            Ui.showRemoteFocus(dialog.getButton(AlertDialog.BUTTON_POSITIVE), 8);
            Ui.showRemoteFocus(dialog.getButton(AlertDialog.BUTTON_NEGATIVE), 8);
            editor.requestFocus();
            editor.selectAll();
        });
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.show();
    }

    private void setRemoteValue(TextView value, EditText editor) {
        value.setText(editor.getText().toString());
        value.setError(null);
    }

    private Spinner spinner(LinearLayout parent, int label, int entries, int selection) {
        TextView caption = label(parent, label);
        Context context = getContext();
        Spinner spinner = new Spinner(context, television ? Spinner.MODE_DIALOG : Spinner.MODE_DROPDOWN);
        spinner.setId(View.generateViewId());
        caption.setLabelFor(spinner.getId());
        if (television) {
            spinner.setPrompt(getContext().getText(label));
            Ui.showRemoteFocus(spinner, 9);
        } else {
            spinner.setPopupBackgroundDrawable(Ui.box(context, Ui.CARD, Ui.OUTLINE, 8));
        }
        ArrayAdapter<CharSequence> values = ArrayAdapter.createFromResource(context, entries,
                android.R.layout.simple_spinner_item);
        values.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(values);
        spinner.setSelection(selection);
        spinner.setBackgroundTintList(ColorStateList.valueOf(Ui.MUTED));
        parent.addView(spinner, MATCH, Ui.dp(context, 46));
        return spinner;
    }

    private Switch toggle(LinearLayout parent, int label, boolean checked) {
        Switch toggle = new Switch(getContext());
        toggle.setText(label);
        toggle.setTextSize(15);
        toggle.setTextColor(Ui.TITLE);
        toggle.setGravity(Gravity.CENTER_VERTICAL);
        toggle.setChecked(checked);
        if (television) Ui.showRemoteFocus(toggle, 9);
        parent.addView(toggle, MATCH, Ui.dp(getContext(), 48));
        return toggle;
    }

    private <T> T invalid(TextView field, int message, boolean showError) {
        if (showError) {
            field.setError(getContext().getText(message));
            field.requestFocus();
        }
        return null;
    }

    private static boolean hasControlCharacters(String text) {
        for (int index = 0; index < text.length(); index++) {
            if (Character.isISOControl(text.charAt(index))) return true;
        }
        return false;
    }
}
