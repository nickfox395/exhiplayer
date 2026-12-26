package com.exhiplayer.app;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.core.view.ViewCompat;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.ui.PlayerView;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import static com.exhiplayer.app.Ui.MATCH;
import static com.exhiplayer.app.Ui.WRAP;

final class PlayerScreen extends LinearLayout {
    final PlayerView playerView;
    final Button sync;
    final Button settings;
    final Button mute;
    final Button addSource;
    final Button controls;
    final Button fullscreenAction;
    final ListView playlist;
    private final boolean television;
    private final TextView source;
    private final TextView emptyTitle;
    private final TextView currentTitle;
    private final TextView currentPosition;
    private final TextView count;
    private final TextView status;
    private final TextView detail;
    private final TextView error;
    private final ProgressBar progress;
    private final LinearLayout header;
    private final LinearLayout body;
    private final LinearLayout stage;
    private final FrameLayout video;
    private final LinearLayout empty;
    private final LinearLayout metadata;
    private final LinearLayout side;
    private final VideoRows rows;
    private String selected = "";
    private List<FtpLibrary.Video> queue = List.of();
    private Set<String> failures = Set.of();
    private boolean remoteControls;

    PlayerScreen(Context context, boolean television) {
        super(context);
        this.television = television;
        setOrientation(VERTICAL);
        setBackgroundColor(Ui.PAGE);

        header = Ui.row(context);
        Ui.vPadding(header, 16, 9, 12);
        LinearLayout brand = Ui.column(context);
        TextView title = Ui.text(context, context.getText(R.string.app_name),
                television ? 28 : 23, Ui.TITLE, true);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        brand.addView(title, MATCH, WRAP);
        source = Ui.text(context, "", 12, Ui.MUTED, false);
        source.setSingleLine();
        source.setEllipsize(TextUtils.TruncateAt.END);
        brand.addView(source, MATCH, WRAP);
        header.addView(brand, new LayoutParams(0, WRAP, 1));
        Ui.gap(header, 8);
        sync = Ui.button(context, R.string.sync, false);
        header.addView(sync, WRAP, WRAP);
        Ui.gap(header, 6);
        settings = Ui.button(context, R.string.settings, true);
        header.addView(settings, WRAP, WRAP);
        addView(header, MATCH, WRAP);

        body = Ui.column(context);
        Ui.vPadding(body, 16, 0, 12);
        addView(body, new LayoutParams(MATCH, 0, 1));

        stage = Ui.column(context);
        video = new FrameLayout(context);
        video.setBackground(Ui.box(context, Color.rgb(8, 13, 16), Ui.OUTLINE, 17));
        video.setClipToOutline(true);
        playerView = (PlayerView) LayoutInflater.from(context).inflate(R.layout.player_view, video, false);
        video.addView(playerView, MATCH, MATCH);
        stage.addView(video, MATCH, MATCH);

        empty = Ui.column(context);
        empty.setGravity(Gravity.CENTER);
        Ui.padding(empty, 12, 7);
        ImageView mark = new ImageView(context);
        mark.setImageResource(R.drawable.ic_launcher);
        empty.addView(mark, Ui.dp(context, 45), Ui.dp(context, 45));
        Ui.gap(empty, 11);
        emptyTitle = Ui.text(context, "", 17, Ui.TITLE, true);
        emptyTitle.setGravity(Gravity.CENTER);
        empty.addView(emptyTitle, MATCH, WRAP);
        Ui.gap(empty, 9);
        addSource = Ui.button(context, R.string.ftp_settings, false);
        empty.addView(addSource, WRAP, WRAP);
        video.addView(empty, MATCH, MATCH);

        metadata = television ? Ui.column(context) : Ui.row(context);
        Ui.vPadding(metadata, 2, 5, 0);
        LinearLayout now = Ui.column(context);
        currentTitle = Ui.text(context, "", 17, Ui.TITLE, true);
        currentTitle.setSingleLine();
        currentTitle.setEllipsize(TextUtils.TruncateAt.END);
        now.addView(currentTitle, MATCH, WRAP);
        currentPosition = Ui.text(context, "", 12, Ui.MUTED, false);
        now.addView(currentPosition, MATCH, WRAP);
        LinearLayout actions = metadata;
        if (television) {
            metadata.addView(now, MATCH, WRAP);
            Ui.gap(metadata, 6);
            actions = Ui.row(context);
            metadata.addView(actions, MATCH, WRAP);
        } else {
            metadata.addView(now, new LayoutParams(0, WRAP, 1));
            Ui.gap(metadata, 7);
        }
        controls = Ui.button(context, R.string.playback_controls, false);
        fullscreenAction = Ui.button(context, R.string.fullscreen, false);
        if (television) {
            actions.addView(controls, WRAP, WRAP);
            Ui.gap(actions, 8);
            actions.addView(fullscreenAction, WRAP, WRAP);
            Ui.gap(actions, 8);
        }
        mute = Ui.button(context, R.string.mute, false);
        actions.addView(mute, WRAP, WRAP);
        stage.addView(metadata, MATCH, WRAP);
        body.addView(stage);

        side = Ui.column(context);
        LinearLayout syncCard = Ui.column(context);
        syncCard.setBackground(Ui.box(context, Ui.CARD, Ui.OUTLINE, 15));
        Ui.padding(syncCard, 12, 8);
        status = Ui.text(context, "", 13, Ui.MUTED, false);
        status.setMaxLines(3);
        status.setEllipsize(TextUtils.TruncateAt.END);
        syncCard.addView(status, MATCH, WRAP);
        detail = Ui.text(context, "", 12, Ui.MUTED, false);
        detail.setVisibility(GONE);
        syncCard.addView(detail, MATCH, WRAP);
        progress = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setVisibility(GONE);
        syncCard.addView(progress, MATCH, Ui.dp(context, 9));
        side.addView(syncCard, MATCH, WRAP);
        error = Ui.text(context, "", 13, Ui.ERROR, false);
        error.setVisibility(GONE);
        error.setMaxLines(2);
        error.setEllipsize(TextUtils.TruncateAt.END);
        error.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        Ui.vPadding(error, 2, 5, 0);
        side.addView(error, MATCH, WRAP);
        Ui.gap(side, 10);

        LinearLayout listCard = Ui.column(context);
        listCard.setBackground(Ui.box(context, Ui.CARD, Ui.OUTLINE, 15));
        listCard.setClipToOutline(true);
        LinearLayout listHeader = Ui.row(context);
        Ui.vPadding(listHeader, 13, 8, 6);
        TextView listTitle = Ui.text(context, context.getText(R.string.playlist),
                television ? 20 : 16, Ui.TITLE, true);
        ViewCompat.setAccessibilityHeading(listTitle, true);
        listHeader.addView(listTitle, new LayoutParams(0, WRAP, 1));
        count = Ui.text(context, "", 12, Ui.MUTED, false);
        listHeader.addView(count, WRAP, WRAP);
        listCard.addView(listHeader, MATCH, WRAP);
        playlist = new ListView(context);
        Ui.padding(playlist, 5, 0);
        playlist.setDivider(null);
        playlist.setSelector(android.R.color.transparent);
        rows = new VideoRows();
        playlist.setAdapter(rows);
        listCard.addView(playlist, new LayoutParams(MATCH, 0, 1));
        side.addView(listCard, new LayoutParams(MATCH, 0, 1));
        body.addView(side);
        if (television) prepareRemoteControls();
        arrange(false);
    }

    @OptIn(markerClass = UnstableApi.class)
    private void prepareRemoteControls() {
        for (Button button : List.of(settings, sync, addSource, controls, fullscreenAction, mute)) {
            button.setId(View.generateViewId());
            button.setFocusable(true);
            button.setTextSize(16);
            Ui.showRemoteFocus(button, 12);
        }
        settings.setFocusableInTouchMode(true);
        playlist.setId(View.generateViewId());
        playlist.setDrawSelectorOnTop(true);
        playlist.setOnFocusChangeListener((view, focused) -> {
            if (focused) playlist.setSelector(Ui.focusBorder(getContext(), 8));
            else playlist.setSelector(android.R.color.transparent);
        });
        playlist.setNextFocusUpId(settings.getId());
        playlist.setNextFocusLeftId(fullscreenAction.getId());
        controls.setNextFocusUpId(sync.getId());
        controls.setNextFocusRightId(fullscreenAction.getId());
        fullscreenAction.setNextFocusLeftId(controls.getId());
        fullscreenAction.setNextFocusRightId(mute.getId());
        mute.setNextFocusLeftId(fullscreenAction.getId());
        mute.setNextFocusRightId(playlist.getId());
        sync.setNextFocusRightId(settings.getId());
        settings.setNextFocusLeftId(sync.getId());

        playerView.setControllerAutoShow(false);
        playerView.setControllerHideOnTouch(false);
        playerView.setControllerAnimationEnabled(false);
        playerView.setControllerShowTimeoutMs(0);
        playerView.hideController();
        playerView.setFocusable(false);
        playerView.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        int[] playerActions = {
                androidx.media3.ui.R.id.exo_prev, androidx.media3.ui.R.id.exo_next,
                androidx.media3.ui.R.id.exo_rew, androidx.media3.ui.R.id.exo_ffwd,
                androidx.media3.ui.R.id.exo_rew_with_amount, androidx.media3.ui.R.id.exo_ffwd_with_amount,
                androidx.media3.ui.R.id.exo_play_pause, androidx.media3.ui.R.id.exo_progress,
                androidx.media3.ui.R.id.exo_settings, androidx.media3.ui.R.id.exo_fullscreen,
                androidx.media3.ui.R.id.exo_minimal_fullscreen, androidx.media3.ui.R.id.exo_overflow_show,
                androidx.media3.ui.R.id.exo_overflow_hide
        };
        for (int id : playerActions) {
            View control = playerView.findViewById(id);
            if (control != null) Ui.showRemoteFocus(control, 10);
        }
        getViewTreeObserver().addOnGlobalFocusChangeListener((oldFocus, newFocus) -> {
            if (remoteControls && newFocus != null && belongsToPlayer(oldFocus)
                    && !belongsToPlayer(newFocus)) {
                setRemoteControls(false, false, false);
            }
        });
    }

    private boolean belongsToPlayer(View view) {
        for (View current = view; current != null; ) {
            if (current == playerView) return true;
            ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    boolean remoteControlsOpen() {
        return remoteControls;
    }

    @OptIn(markerClass = UnstableApi.class)
    void setRemoteControls(boolean open, boolean fullscreen, boolean restoreFocus) {
        remoteControls = open;
        if (open) {
            playerView.setFocusable(true);
            playerView.setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
            playerView.showController();
            View play = playerView.findViewById(androidx.media3.ui.R.id.exo_play_pause);
            if (play == null || !play.requestFocus()) playerView.requestFocus();
        } else {
            playerView.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            playerView.setFocusable(fullscreen);
            playerView.hideController();
            if (restoreFocus) {
                if (fullscreen) playerView.requestFocus();
                else if (!controls.requestFocus()) settings.requestFocus();
            }
        }
    }

    void arrange(boolean fullscreen) {
        boolean landscape = television || getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        int horizontal = television ? Math.max(24, getResources().getConfiguration().screenWidthDp / 20) : 16;
        int vertical = television ? Math.max(14, getResources().getConfiguration().screenHeightDp / 20) : 12;
        header.setVisibility(fullscreen ? GONE : VISIBLE);
        side.setVisibility(fullscreen ? GONE : VISIBLE);
        metadata.setVisibility(!fullscreen && playerView.getUseController() ? VISIBLE : GONE);
        Ui.vPadding(header, horizontal, television ? vertical : 9, 12);
        Ui.vPadding(body, fullscreen ? 0 : horizontal, 0, fullscreen ? 0 : vertical);
        body.setOrientation(landscape && !fullscreen ? HORIZONTAL : VERTICAL);
        body.setGravity(Gravity.TOP);
        video.setClipToOutline(!fullscreen);
        if (fullscreen) {
            stage.setLayoutParams(new LayoutParams(MATCH, MATCH));
        } else if (landscape) {
            stage.setLayoutParams(new LayoutParams(0, MATCH, 1.55f));
            LayoutParams params = new LayoutParams(0, MATCH, 1);
            params.setMarginStart(Ui.dp(getContext(), 12));
            side.setLayoutParams(params);
        } else {
            stage.setLayoutParams(new LayoutParams(MATCH, 0, 1.03f));
            LayoutParams params = new LayoutParams(MATCH, 0, 1);
            params.topMargin = Ui.dp(getContext(), 10);
            side.setLayoutParams(params);
        }
        video.setLayoutParams(new LayoutParams(MATCH, 0, 1));
    }

    void showSource(Settings.Source ftp, boolean checking, boolean emptyDirectory) {
        source.setText(ftp.configured()
                ? getResources().getString(R.string.source_format, ftp.displayAddress()) : "FTP");
        emptyTitle.setText(!ftp.configured() ? R.string.empty_player
                : emptyDirectory && !checking ? R.string.empty_directory : R.string.waiting_for_videos);
        addSource.setVisibility(ftp.configured() ? GONE : VISIBLE);
        if (television) updateRemoteRoute();
    }

    void showQueue(List<FtpLibrary.Video> videos, int index, FtpLibrary.Video retiring,
                   Set<String> failed, boolean fullscreen) {
        int focusedRow = television && playlist.hasFocus() ? playlist.getSelectedItemPosition() : -1;
        String focusedName = focusedRow >= 0 && focusedRow < queue.size() ? queue.get(focusedRow).name() : "";
        boolean queueChanged = !queue.equals(videos);
        String activeId = index >= 0 && index < videos.size() ? videos.get(index).localName() : "";
        boolean rowsChanged = queueChanged || !selected.equals(activeId) || !failures.equals(failed);
        queue = videos;
        failures = Set.copyOf(failed);
        boolean hasCurrent = index >= 0 && index < queue.size();
        selected = activeId;
        currentTitle.setText(hasCurrent ? queue.get(index).name() : retiring == null ? "" : retiring.name());
        currentPosition.setText(hasCurrent
                ? getResources().getString(R.string.playing_position, index + 1, queue.size())
                : retiring == null ? "" : getResources().getString(R.string.current_video_retiring));
        boolean hasVideos = !queue.isEmpty() || retiring != null;
        metadata.setVisibility(!fullscreen && hasVideos ? VISIBLE : GONE);
        empty.setVisibility(hasVideos ? GONE : VISIBLE);
        if (playerView.getUseController() != hasVideos) playerView.setUseController(hasVideos);
        count.setText(getResources().getString(R.string.video_count, queue.size()));
        if (rowsChanged) rows.notifyDataSetChanged();
        if (television) {
            updateRemoteRoute();
            if (queueChanged && focusedRow >= 0 && !queue.isEmpty()) {
                int target = Math.min(focusedRow, queue.size() - 1);
                for (int row = 0; row < queue.size(); row++) {
                    if (queue.get(row).name().equals(focusedName)) {
                        target = row;
                        break;
                    }
                }
                playlist.setSelection(target);
            }
        }
    }

    private void updateRemoteRoute() {
        boolean hasVideos = playerView.getUseController();
        boolean hasRows = !queue.isEmpty();
        playlist.setFocusable(hasRows);
        sync.setNextFocusDownId(hasRows ? playlist.getId()
                : hasVideos ? controls.getId() : addSource.getId());
        settings.setNextFocusDownId(sync.getNextFocusDownId());
        addSource.setNextFocusUpId(settings.getId());
        if (!hasVideos && remoteControls) setRemoteControls(false, false, false);
    }

    void showStatus(String message, String additional, int percent, boolean busy, boolean failed) {
        status.setText(message);
        status.setTextColor(failed ? Ui.ERROR : Ui.MUTED);
        detail.setText(additional);
        detail.setVisibility(additional.isEmpty() ? GONE : VISIBLE);
        progress.setVisibility(busy ? VISIBLE : GONE);
        progress.setIndeterminate(percent < 0);
        if (percent >= 0) progress.setProgress(percent);
    }

    void showPlaybackError(String message) {
        error.setText(message);
        error.setVisibility(message.isEmpty() ? GONE : VISIBLE);
    }

    private final class VideoRows extends BaseAdapter {
        @Override public int getCount() { return queue.size(); }
        @Override public FtpLibrary.Video getItem(int position) { return queue.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int index, View recycled, ViewGroup parent) {
            Context context = getContext();
            LinearLayout row;
            if (recycled == null) {
                row = Ui.row(context);
                Ui.padding(row, 9, 4);
                row.setMinimumHeight(Ui.dp(context, television ? 54 : 44));
                TextView number = Ui.text(context, "", television ? 14 : 12, Ui.MUTED, false);
                number.setTypeface(Typeface.MONOSPACE);
                row.addView(number, Ui.dp(context, 34), WRAP);
                TextView filename = Ui.text(context, "", television ? 17 : 14, Ui.TITLE, false);
                filename.setSingleLine();
                filename.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                row.addView(filename, new LayoutParams(0, WRAP, 1));
            } else {
                row = (LinearLayout) recycled;
            }
            FtpLibrary.Video video = getItem(index);
            boolean active = selected.equals(video.localName());
            boolean failed = failures.contains(video.localName());
            row.setBackground(Ui.ripple(context, active ? Ui.SELECTED : Ui.CARD, 0, 8));
            row.setActivated(active);
            TextView number = (TextView) row.getChildAt(0);
            number.setText(active ? "▶" : String.format(Locale.ROOT, "%02d", index + 1));
            number.setTextColor(active ? Ui.ACCENT : Ui.MUTED);
            TextView filename = (TextView) row.getChildAt(1);
            filename.setText(failed ? getResources().getString(R.string.failed_video, video.name())
                    : video.name());
            filename.setTextColor(failed ? Ui.ERROR : active ? Ui.ACCENT : Ui.TITLE);
            return row;
        }
    }
}
