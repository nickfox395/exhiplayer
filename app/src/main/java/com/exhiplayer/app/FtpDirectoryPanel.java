package com.exhiplayer.app;

import android.content.Context;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.List;

import static com.exhiplayer.app.Ui.MATCH;
import static com.exhiplayer.app.Ui.WRAP;

final class FtpDirectoryPanel extends LinearLayout {
    record Entry(String name, boolean directory) {}

    final Settings.Source login;
    final Button back;
    final Button up;
    final Button confirm;
    final ListView entries;
    private final boolean television;
    private final TextView location;
    private final TextView status;
    private final ProgressBar progress;
    private final ArrayAdapter<Entry> rows;
    private FtpLibrary.Directory current;

    FtpDirectoryPanel(Context context, Settings.Source login, boolean television) {
        super(context);
        this.login = login;
        this.television = television;
        setOrientation(VERTICAL);
        setBackgroundColor(Ui.PAGE);
        int horizontal = television ? Math.max(24, getResources().getConfiguration().screenWidthDp / 20) : 18;
        int vertical = television ? Math.max(14, getResources().getConfiguration().screenHeightDp / 20) : 12;
        Ui.padding(this, horizontal, vertical);

        LinearLayout header = Ui.row(context);
        back = Ui.button(context, R.string.back, false);
        header.addView(back, WRAP, WRAP);
        Ui.gap(header, 12);
        TextView title = Ui.text(context, context.getText(R.string.ftp_choose_directory),
                television ? 25 : 21, Ui.TITLE, true);
        title.setMaxLines(2);
        header.addView(title, new LayoutParams(0, WRAP, 1));
        addView(header, MATCH, WRAP);
        Ui.gap(this, 14);

        LinearLayout card = Ui.column(context);
        card.setBackground(Ui.box(context, Ui.CARD, Ui.OUTLINE, 16));
        Ui.padding(card, 12, 10);
        addView(card, new LayoutParams(MATCH, 0, 1));
        location = Ui.text(context, login.displayAddress(), television ? 19 : 16, Ui.TITLE, true);
        location.setMaxLines(3);
        location.setEllipsize(TextUtils.TruncateAt.END);
        Ui.vPadding(location, 4, 2, 4);
        card.addView(location, MATCH, WRAP);
        status = Ui.text(context, "", 14, Ui.MUTED, false);
        status.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        Ui.vPadding(status, 4, 0, 6);
        card.addView(status, MATCH, WRAP);
        progress = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setVisibility(GONE);
        card.addView(progress, MATCH, Ui.dp(context, 8));
        Ui.gap(card, 5);

        entries = new ListView(context);
        entries.setDivider(null);
        entries.setSelector(android.R.color.transparent);
        rows = new ArrayAdapter<Entry>(context, android.R.layout.simple_list_item_1) {
            @Override
            public View getView(int position, View recycled, ViewGroup parent) {
                LinearLayout row;
                if (recycled == null) {
                    row = Ui.row(context);
                    row.setMinimumHeight(Ui.dp(context, television ? 54 : 48));
                    Ui.padding(row, 12, 6);
                    row.addView(Ui.text(context, "", television ? 19 : 16, Ui.TITLE, false),
                            new LayoutParams(0, WRAP, 1));
                    Ui.gap(row, 12);
                    row.addView(Ui.text(context, "", television ? 15 : 13, Ui.MUTED, false), WRAP, WRAP);
                } else {
                    row = (LinearLayout) recycled;
                }
                Entry entry = getItem(position);
                TextView name = (TextView) row.getChildAt(0);
                TextView type = (TextView) row.getChildAt(2);
                name.setText(entry.name());
                type.setText(entry.directory() ? R.string.ftp_entry_directory : R.string.ftp_entry_video);
                type.setTextColor(entry.directory() ? Ui.ACCENT : Ui.MUTED);
                row.setBackground(entry.directory() ? Ui.ripple(context, Color.TRANSPARENT, 0, 8) : null);
                return row;
            }
        };
        entries.setAdapter(rows);
        card.addView(entries, new LayoutParams(MATCH, 0, 1));
        Ui.gap(this, 10);

        LinearLayout actions = Ui.row(context);
        up = Ui.button(context, R.string.ftp_parent_directory, false);
        actions.addView(up, WRAP, WRAP);
        Ui.gap(actions, 10);
        confirm = Ui.button(context, R.string.ftp_confirm_directory, true);
        actions.addView(confirm, new LayoutParams(0, WRAP, 1));
        addView(actions, MATCH, WRAP);

        if (television) {
            for (Button button : new Button[] {back, up, confirm}) {
                button.setId(View.generateViewId());
                button.setFocusable(true);
                button.setTextSize(16);
                Ui.showRemoteFocus(button, 12);
            }
            entries.setId(View.generateViewId());
            entries.setDrawSelectorOnTop(true);
            entries.setOnFocusChangeListener((view, focused) -> {
                if (focused) entries.setSelector(Ui.focusBorder(context, 8));
                else entries.setSelector(android.R.color.transparent);
            });
            entries.setNextFocusRightId(confirm.getId());
            entries.setNextFocusDownId(confirm.getId());
            entries.setNextFocusUpId(back.getId());
            up.setNextFocusRightId(confirm.getId());
            confirm.setNextFocusLeftId(up.getId());
            confirm.setNextFocusUpId(entries.getId());
        }
        updateButtons(false);
    }

    FtpLibrary.Directory current() {
        return current;
    }

    void showLoading() {
        status.setText(current == null ? R.string.connecting : R.string.ftp_browse_loading);
        status.setTextColor(Ui.MUTED);
        progress.setVisibility(VISIBLE);
        updateButtons(true);
    }

    void showDirectory(FtpLibrary.Directory directory) {
        current = directory;
        location.setText(getResources().getString(R.string.ftp_current_directory, directory.path()));
        List<String> children = directory.children();
        List<String> videos = directory.videos();
        rows.setNotifyOnChange(false);
        rows.clear();
        for (String name : children) rows.add(new Entry(name, true));
        for (String name : videos) rows.add(new Entry(name, false));
        rows.notifyDataSetChanged();
        status.setText(getResources().getString(R.string.ftp_directory_contents,
                children.size(), videos.size()));
        status.setTextColor(Ui.MUTED);
        progress.setVisibility(GONE);
        updateButtons(false);
        entries.setSelection(0);
        if (television) {
            boolean hasEntries = !children.isEmpty() || !videos.isEmpty();
            entries.setFocusable(hasEntries);
            back.setNextFocusDownId(hasEntries ? entries.getId() : confirm.getId());
            if (children.isEmpty()) {
                confirm.requestFocus();
            } else {
                entries.requestFocus();
            }
        }
    }

    void showError(String message) {
        progress.setVisibility(GONE);
        status.setText(getResources().getString(R.string.ftp_browse_error, message));
        status.setTextColor(Ui.ERROR);
        updateButtons(false);
    }

    private void updateButtons(boolean loading) {
        up.setEnabled(current != null && !current.isRoot());
        confirm.setEnabled(current != null);
        for (Button button : new Button[] {up, confirm}) {
            button.setClickable(button.isEnabled() && !loading);
            button.setAlpha(button.isClickable() ? 1 : 0.5f);
        }
    }
}
