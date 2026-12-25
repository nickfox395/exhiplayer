package com.exhiplayer.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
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
    private final EditText host;
    private final EditText port;
    private final EditText username;
    private final EditText password;
    private final EditText directory;
    private final Spinner encoding;
    private final Spinner repeat;
    private final Spinner order;
    private final Switch autoplay;
    private final Switch startupSync;
    private final Switch stayAwake;
    private final Switch periodicSync;
    private final EditText syncMinutes;
    private final int savedSyncMinutes;
    private final TextView testStatus;
    final Button test;
    final Button save;

    SettingsPanel(Context context, Settings.Config config, Runnable goBack) {
        super(context);
        setOrientation(VERTICAL);
        setBackgroundColor(Ui.PAGE);
        setFocusableInTouchMode(true);

        LinearLayout header = Ui.row(context);
        Ui.padding(header, 18, 10);
        Button back = Ui.button(context, R.string.back, false);
        back.setOnClickListener(view -> goBack.run());
        header.addView(back, WRAP, WRAP);
        Ui.gap(header, 14);
        header.addView(Ui.text(context, context.getText(R.string.settings), 23, Ui.TITLE, true));
        addView(header, MATCH, WRAP);

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        LinearLayout body = Ui.column(context);
        Ui.vPadding(body, 18, 2, 16);
        scroll.addView(body, MATCH, WRAP);
        addView(scroll, new LayoutParams(MATCH, 0, 1));

        LinearLayout ftp = section(body, R.string.ftp_settings);
        Settings.Source source = config.source();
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
        directory = input(ftp, R.string.ftp_directory, R.string.ftp_directory_hint, source.directory(),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        encoding = spinner(ftp, R.string.ftp_encoding, R.array.ftp_encodings,
                "GB18030".equals(source.encoding()) ? 1 : 0);
        Ui.gap(ftp, 10);
        ftp.addView(Ui.text(context, context.getText(R.string.ftp_directory_note), 13, Ui.MUTED, false));
        Ui.gap(ftp, 12);
        test = Ui.button(context, R.string.test_connection, false);
        ftp.addView(test, WRAP, WRAP);
        testStatus = Ui.text(context, "", 13, Ui.MUTED, false);
        testStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        testStatus.setVisibility(GONE);
        ftp.addView(testStatus, MATCH, WRAP);

        Ui.gap(body, 14);
        LinearLayout playback = section(body, R.string.loop_settings);
        repeat = spinner(playback, R.string.loop_mode, R.array.repeat_modes, config.repeat().ordinal());
        order = spinner(playback, R.string.play_order, R.array.play_orders, config.order().ordinal());
        autoplay = toggle(playback, R.string.autoplay, config.autoPlay());
        stayAwake = toggle(playback, R.string.stay_awake, config.stayAwake());

        Ui.gap(body, 14);
        LinearLayout sync = section(body, R.string.sync_settings);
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

        LinearLayout footer = Ui.row(context);
        Ui.vPadding(footer, 18, 4, 12);
        save = Ui.button(context, R.string.save, true);
        footer.addView(save, MATCH, WRAP);
        addView(footer, MATCH, WRAP);
        requestFocus();
    }

    Settings.Config read() {
        return read(true);
    }

    Settings.Config readForTest() {
        return read(false);
    }

    private Settings.Config read(boolean validateSchedule) {
        String hostname = host.getText().toString().trim();
        if (hostname.startsWith("[") && hostname.endsWith("]")) {
            hostname = hostname.substring(1, hostname.length() - 1);
        }
        if (hostname.isEmpty() || hasControlCharacters(hostname) || hostname.matches(".*\\s.*")
                || hostname.contains("/") || hostname.contains("\\") || hostname.contains("@")
                || (hostname.indexOf(':') >= 0 && hostname.indexOf(':') == hostname.lastIndexOf(':'))) {
            return invalid(host, R.string.host_invalid);
        }
        int number;
        try {
            number = Integer.parseInt(port.getText().toString().trim());
        } catch (NumberFormatException exception) {
            return invalid(port, R.string.port_invalid);
        }
        if (number < 1 || number > 65535) return invalid(port, R.string.port_invalid);
        String user = username.getText().toString().trim();
        String pass = password.getText().toString();
        String path = directory.getText().toString();
        if (hasControlCharacters(user)) return invalid(username, R.string.ftp_field_invalid);
        if (hasControlCharacters(pass)) return invalid(password, R.string.ftp_field_invalid);
        if (hasControlCharacters(path)) return invalid(directory, R.string.ftp_field_invalid);
        int minutes = savedSyncMinutes;
        if (validateSchedule && periodicSync.isChecked()) {
            try {
                minutes = Integer.parseInt(syncMinutes.getText().toString().trim());
            } catch (NumberFormatException exception) {
                return invalid(syncMinutes, R.string.sync_minutes_invalid);
            }
            if (minutes < 1 || minutes > Settings.MAX_SYNC_MINUTES) {
                return invalid(syncMinutes, R.string.sync_minutes_invalid);
            }
        }
        Settings.Source source = new Settings.Source(hostname, number, user.isEmpty() ? "anonymous" : user,
                pass, path.isEmpty() ? "/" : path, encoding.getSelectedItem().toString());
        return new Settings.Config(source, Settings.Repeat.values()[repeat.getSelectedItemPosition()],
                Settings.Order.values()[order.getSelectedItemPosition()], autoplay.isChecked(),
                startupSync.isChecked(), stayAwake.isChecked(), periodicSync.isChecked(), minutes);
    }

    void showStatus(String status, boolean error) {
        testStatus.setText(status);
        testStatus.setTextColor(error ? Ui.ERROR : Ui.MUTED);
        testStatus.setVisibility(status.isEmpty() ? GONE : VISIBLE);
        Ui.vPadding(testStatus, 0, 8, 0);
    }

    void setBusy(boolean busy) {
        test.setEnabled(!busy);
        save.setEnabled(!busy);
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

    private EditText input(LinearLayout parent, int label, int hint, String value, int type) {
        TextView caption = label(parent, label);
        Context context = getContext();
        EditText edit = new EditText(context);
        edit.setId(View.generateViewId());
        caption.setLabelFor(edit.getId());
        edit.setTextSize(16);
        edit.setTextColor(Ui.TITLE);
        edit.setHintTextColor(Ui.MUTED);
        edit.setSingleLine(true);
        edit.setInputType(type);
        edit.setText(value);
        if (hint != 0) edit.setHint(hint);
        edit.setBackground(Ui.box(context, Ui.FIELD, Ui.OUTLINE, 9));
        Ui.padding(edit, 11, 0);
        parent.addView(edit, MATCH, Ui.dp(context, 48));
        return edit;
    }

    private Spinner spinner(LinearLayout parent, int label, int entries, int selection) {
        TextView caption = label(parent, label);
        Context context = getContext();
        Spinner spinner = new Spinner(context, Spinner.MODE_DROPDOWN);
        spinner.setId(View.generateViewId());
        caption.setLabelFor(spinner.getId());
        spinner.setPopupBackgroundDrawable(Ui.box(context, Ui.CARD, Ui.OUTLINE, 8));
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
        parent.addView(toggle, MATCH, Ui.dp(getContext(), 48));
        return toggle;
    }

    private Settings.Config invalid(EditText field, int message) {
        field.setError(getContext().getText(message));
        field.requestFocus();
        return null;
    }

    private static boolean hasControlCharacters(String text) {
        return text.chars().anyMatch(Character::isISOControl);
    }
}
