package com.exhiplayer.app;

import android.content.Context;
import android.graphics.Color;
import android.net.Uri;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

import java.io.File;

import static com.exhiplayer.app.Ui.MATCH;
import static com.exhiplayer.app.Ui.WRAP;

final class FtpVideoPreview extends LinearLayout {
    final Button back;
    final ExoPlayer player;
    private final String filename;
    private final boolean television;
    private final PlayerView video;
    private final LinearLayout transfer;
    private final TextView status;
    private final ProgressBar progress;
    private final TextView detail;

    @OptIn(markerClass = UnstableApi.class)
    FtpVideoPreview(Context context, String filename, boolean television, Runnable playbackStateChanged) {
        super(context);
        this.filename = filename;
        this.television = television;
        setOrientation(VERTICAL);
        setBackgroundColor(Ui.PAGE);
        int horizontal = television ? Math.max(24, getResources().getConfiguration().screenWidthDp / 20) : 14;
        int vertical = television ? Math.max(14, getResources().getConfiguration().screenHeightDp / 20) : 10;
        Ui.padding(this, horizontal, vertical);

        LinearLayout header = Ui.row(context);
        back = Ui.button(context, R.string.back, false);
        header.addView(back, WRAP, WRAP);
        Ui.gap(header, 14);
        TextView title = Ui.text(context, getResources().getString(R.string.ftp_preview_title, filename),
                television ? 22 : 17, Ui.TITLE, true);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(title, new LayoutParams(0, WRAP, 1));
        addView(header, MATCH, WRAP);
        Ui.gap(this, 12);

        FrameLayout stage = new FrameLayout(context);
        stage.setBackground(Ui.box(context, Color.BLACK, Ui.OUTLINE, 14));
        stage.setClipToOutline(true);
        addView(stage, new LayoutParams(MATCH, 0, 1));
        video = (PlayerView) LayoutInflater.from(context).inflate(R.layout.player_view, stage, false);
        video.setShowNextButton(false);
        video.setShowPreviousButton(false);
        video.setUseController(false);
        stage.addView(video);

        transfer = Ui.column(context);
        transfer.setGravity(Gravity.CENTER);
        Ui.padding(transfer, 24, 12);
        stage.addView(transfer, MATCH, MATCH);
        status = Ui.text(context, context.getText(R.string.ftp_preview_downloading), 17, Ui.TITLE, true);
        status.setGravity(Gravity.CENTER);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        transfer.addView(status, MATCH, WRAP);
        Ui.gap(transfer, 10);
        progress = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setMax(100);
        transfer.addView(progress, Ui.dp(context, 180), Ui.dp(context, 10));
        detail = Ui.text(context, "", 14, Ui.MUTED, false);
        detail.setGravity(Gravity.CENTER);
        transfer.addView(detail, MATCH, WRAP);

        if (television) {
            back.setFocusable(true);
            Ui.showRemoteFocus(back, 12);
            video.setControllerAutoShow(false);
            video.setFocusable(false);
        }

        player = new ExoPlayer.Builder(context)
                .setAudioAttributes(AudioAttributes.DEFAULT, true)
                .setHandleAudioBecomingNoisy(true)
                .setSeekBackIncrementMs(10_000)
                .setSeekForwardIncrementMs(10_000)
                .build();
        player.addListener(new Player.Listener() {
            @Override public void onEvents(@NonNull Player source, @NonNull Player.Events events) {
                if (events.containsAny(Player.EVENT_PLAY_WHEN_READY_CHANGED,
                        Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_IS_PLAYING_CHANGED)) {
                    playbackStateChanged.run();
                }
            }

            @Override public void onPlayerError(@NonNull PlaybackException error) {
                showError(context.getString(R.string.ftp_preview_play_failed));
            }
        });
        video.setPlayer(player);
    }

    void showProgress(long bytes, long size) {
        progress.setIndeterminate(size <= 0);
        String received = Formatter.formatShortFileSize(getContext(), bytes);
        if (size > 0) {
            progress.setProgress((int) Math.min(100, bytes * 100.0 / size));
            detail.setText(getResources().getString(R.string.sync_download_detail, received,
                    Formatter.formatShortFileSize(getContext(), size)));
        } else {
            detail.setText(received);
        }
    }

    void playFile(File file, boolean muted) {
        transfer.setVisibility(GONE);
        video.setUseController(true);
        player.setVolume(muted ? 0 : 1);
        player.setMediaItem(new MediaItem.Builder().setUri(Uri.fromFile(file))
                .setMediaMetadata(new MediaMetadata.Builder().setTitle(filename).build())
                .build());
        player.prepare();
        player.play();
        if (television) {
            video.setFocusable(true);
            video.requestFocus();
        }
    }

    void showError(String message) {
        video.setUseController(false);
        transfer.setVisibility(VISIBLE);
        progress.setVisibility(GONE);
        detail.setVisibility(GONE);
        status.setText(message);
        status.setTextColor(Ui.ERROR);
        if (television) back.requestFocus();
    }

    @OptIn(markerClass = UnstableApi.class)
    boolean handleMediaKey(KeyEvent event) {
        return video.getUseController() && video.dispatchMediaKeyEvent(event);
    }

    void release() {
        video.setPlayer(null);
        player.release();
    }
}
