package com.exhiplayer.app;

import android.app.AlertDialog;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.Formatter;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.MediaSession;

import java.io.File;
import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class MainActivity extends ComponentActivity {
    private record DirectoryPreview(FtpVideoPreview view, FtpLibrary.Operation request,
                                    int directoryRow, boolean restoreMain, boolean resumeMain) {}

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final ExecutorService FILE_CLEANUP = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable periodicSync = this::startSync;
    private final Set<String> failedVideos = new HashSet<>();
    private Settings settings;
    private Settings.Config config;
    private FtpLibrary library;
    private FtpLibrary.Catalog catalog = FtpLibrary.Catalog.EMPTY;
    private FtpLibrary.Operation operation;
    private boolean syncing;
    private boolean clearing;
    private boolean automaticSyncPaused;
    private boolean credentialsUnavailable;
    private FrameLayout root;
    private PlayerScreen screen;
    private SettingsPanel panel;
    private FtpDirectoryPanel directoryPanel;
    private DirectoryPreview preview;
    private ExoPlayer player;
    private MediaSession mediaSession;
    private List<FtpLibrary.Video> queue = List.of();
    private FtpLibrary.Video retiringVideo;
    private String resumeVideo = "";
    private long resumePosition;
    private boolean resumePlaying;
    private boolean fullscreen;
    private boolean television;
    private boolean muted;
    private float speed = 1;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        television = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK)
                == Configuration.UI_MODE_TYPE_TELEVISION
                || getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK);
        settings = new Settings(this);
        Settings.Loaded loaded = settings.load();
        config = loaded.config();
        credentialsUnavailable = loaded.credentialError();
        library = new FtpLibrary(this);
        FtpLibrary.CacheState cache = library.loadState();
        catalog = cache.catalog();
        automaticSyncPaused = cache.automaticSyncPaused();

        root = new FrameLayout(this) {
            @Override public boolean dispatchKeyEvent(KeyEvent event) {
                return handleRemoteKey(event) || super.dispatchKeyEvent(event);
            }
        };
        root.setBackgroundColor(Ui.PAGE);
        screen = new PlayerScreen(this, television);
        root.addView(screen);
        setContentView(root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets padding = insets.getInsets(WindowInsetsCompat.Type.displayCutout()
                    | (fullscreen ? 0 : WindowInsetsCompat.Type.systemBars()));
            Insets keyboard = insets.getInsets(WindowInsetsCompat.Type.ime());
            view.setPadding(padding.left, padding.top, padding.right,
                    Math.max(padding.bottom, keyboard.bottom));
            return insets;
        });
        screen.settings.setOnClickListener(view -> openSettings());
        screen.addSource.setOnClickListener(view -> openSettings());
        screen.sync.setOnClickListener(view -> {
            if (syncing) cancelSync();
            else startSync();
        });
        screen.mute.setOnClickListener(view -> {
            muted = !muted;
            updateMute();
        });
        screen.playlist.setOnItemClickListener((parent, view, index, id) -> selectVideo(index));
        screen.playerView.setFullscreenButtonClickListener(this::setFullscreen);
        if (television) {
            screen.controls.setOnClickListener(view -> screen.setRemoteControls(true, fullscreen, true));
            screen.fullscreenAction.setOnClickListener(view -> setFullscreen(true));
        }
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (preview != null) closeVideoPreview(true);
                else if (directoryPanel != null) closeDirectoryBrowser();
                else if (panel != null) closeSettings();
                else if (television && screen.remoteControlsOpen()) {
                    screen.setRemoteControls(false, fullscreen, true);
                } else if (fullscreen) setFullscreen(false);
                else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                    setEnabled(true);
                }
            }
        });

        rebuildQueue(false);
        if (state != null) {
            resumeVideo = state.getString("video", resumeVideo);
            resumePosition = state.getLong("position");
            resumePlaying = state.getBoolean("playing");
            muted = state.getBoolean("muted");
            speed = state.getFloat("speed", 1);
            if (state.getBoolean("fullscreen") && !queue.isEmpty()) setFullscreen(true);
        }
        refreshSource();
        if (credentialsUnavailable) {
            status(getString(R.string.credential_failed), true);
        } else if (config.source().configured() && automaticSyncPaused) {
            status(getString(R.string.local_videos_cleared), false);
        } else if (config.source().configured() && config.startupSync()) {
            startSync();
        } else if (!queue.isEmpty()) {
            status(getString(R.string.cached_status, queue.size()), false);
        } else if (config.source().configured()) {
            status(getString(R.string.ready_to_sync), false);
        } else {
            status(getString(R.string.not_configured), false);
        }
        if (television && !fullscreen) screen.settings.requestFocus();
    }

    @Override
    protected void onStart() {
        super.onStart();
        player = new ExoPlayer.Builder(this)
                .setAudioAttributes(AudioAttributes.DEFAULT, true)
                .setHandleAudioBecomingNoisy(true)
                .setSeekBackIncrementMs(10_000)
                .setSeekForwardIncrementMs(10_000)
                .build();
        player.addListener(new Player.Listener() {
            @Override
            public void onEvents(@NonNull Player source, @NonNull Player.Events events) {
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) refreshQueue();
                if (retiringVideo != null && events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAYER_ERROR)) {
                    main.post(MainActivity.this::removeFinishedVideo);
                }
                if (events.containsAny(Player.EVENT_PLAY_WHEN_READY_CHANGED,
                        Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_IS_PLAYING_CHANGED)) {
                    updateAwake();
                }
            }

            @Override public void onPlayerError(@NonNull PlaybackException exception) {
                handleVideoError();
            }
        });
        player.setPlaybackSpeed(speed);
        if (television) mediaSession = new MediaSession.Builder(this, player).build();
        screen.playerView.setPlayer(player);
        applyPlaybackSettings();
        updateMute();
        if (!clearing) bindQueue();
        scheduleSync();
    }

    @Override
    protected void onStop() {
        main.removeCallbacks(periodicSync);
        DirectoryPreview stoppedPreview = preview;
        if (stoppedPreview != null) closeVideoPreview(false);
        if (player != null) {
            capturePlayback();
            if (stoppedPreview != null && stoppedPreview.resumeMain()) resumePlaying = true;
            screen.playerView.setPlayer(null);
            if (mediaSession != null) {
                mediaSession.release();
                mediaSession = null;
            }
            player.release();
            player = null;
        }
        updateAwake();
        super.onStop();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle state) {
        capturePlayback();
        state.putString("video", resumeVideo);
        state.putLong("position", resumePosition);
        state.putBoolean("playing", resumePlaying || (preview != null && preview.resumeMain()));
        state.putBoolean("muted", muted);
        state.putBoolean("fullscreen", fullscreen);
        state.putFloat("speed", speed);
        super.onSaveInstanceState(state);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration configuration) {
        super.onConfigurationChanged(configuration);
        screen.arrange(fullscreen);
        ViewCompat.requestApplyInsets(root);
    }

    @Override
    protected void onDestroy() {
        if (operation != null) operation.cancel();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @OptIn(markerClass = UnstableApi.class)
    private boolean handleRemoteKey(KeyEvent event) {
        if (television && preview != null) return preview.view().handleMediaKey(event);
        if (television && panel == null && player != null && screen.playerView.getUseController()) {
            if (screen.playerView.dispatchMediaKeyEvent(event)) return true;
            if (fullscreen && !screen.remoteControlsOpen()) {
                int key = event.getKeyCode();
                boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
                switch (key) {
                    case KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                        if (down && event.getRepeatCount() == 0) togglePlayback();
                        return true;
                    }
                    case KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (down) player.seekBack();
                        return true;
                    }
                    case KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (down) player.seekForward();
                        return true;
                    }
                    case KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (down && event.getRepeatCount() == 0) screen.setRemoteControls(true, true, true);
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void togglePlayback() {
        int state = player.getPlaybackState();
        if (player.getPlayWhenReady() && state != Player.STATE_ENDED && state != Player.STATE_IDLE) {
            player.pause();
        } else {
            if (state == Player.STATE_IDLE) player.prepare();
            if (state == Player.STATE_ENDED) player.seekToDefaultPosition();
            player.play();
        }
    }

    private void openSettings() {
        if (panel != null) return;
        main.removeCallbacks(periodicSync);
        panel = new SettingsPanel(this, config, television, !credentialsUnavailable, this::closeSettings);
        root.addView(panel);
        screen.setVisibility(View.INVISIBLE);
        if (television) panel.back.requestFocus();
        else panel.requestFocus();
        panel.browse.setOnClickListener(view -> openDirectoryBrowser());
        panel.save.setOnClickListener(view -> saveSettings(false));
        panel.clearVideos.setOnClickListener(view -> confirmClearVideos());
        panel.setBusy(operation != null);
        panel.setCleanupEnabled(operation == null || syncing);
        if (clearing) panel.showCleanupStatus(getString(R.string.clearing_local_videos), false);
        else if (automaticSyncPaused) panel.showCleanupStatus(getString(R.string.local_videos_cleared), false);
        if (syncing) panel.showStatus(getString(R.string.settings_busy), false);
        else if (credentialsUnavailable) panel.showStatus(getString(R.string.credential_failed), true);
    }

    private void closeSettings() {
        hideSettingsKeyboard();
        root.removeView(panel);
        panel = null;
        screen.setVisibility(View.VISIBLE);
        if (television) screen.settings.requestFocus();
        scheduleSync();
    }

    private void hideSettingsKeyboard() {
        InputMethodManager keyboard = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(panel.getWindowToken(), 0);
    }

    private void saveSettings(boolean directoryConfirmed) {
        if (operation != null) return;
        Settings.Config updated = panel.read();
        if (updated == null) return;
        try {
            settings.save(updated);
        } catch (GeneralSecurityException | IOException exception) {
            panel.showStatus(getString(R.string.save_failed), true);
            return;
        }
        boolean sourceChanged = !updated.source().equals(config.source()) || credentialsUnavailable;
        boolean libraryChanged = !updated.source().id().equals(config.source().id());
        config = updated;
        credentialsUnavailable = false;
        closeSettings();
        rebuildQueue(!libraryChanged);
        applyPlaybackSettings();
        refreshSource();
        if (sourceChanged || directoryConfirmed) startSync();
    }

    private void openDirectoryBrowser() {
        if (operation != null) return;
        Settings.Source login = panel.readLogin();
        if (login == null) return;
        hideSettingsKeyboard();
        FtpDirectoryPanel browser = new FtpDirectoryPanel(this, login, television);
        directoryPanel = browser;
        browser.back.setOnClickListener(view -> closeDirectoryBrowser());
        browser.up.setOnClickListener(view -> loadDirectory(".."));
        browser.confirm.setOnClickListener(view -> confirmDirectory());
        browser.entries.setOnItemClickListener((parent, row, index, id) -> {
            FtpDirectoryPanel.Entry entry = (FtpDirectoryPanel.Entry) parent.getItemAtPosition(index);
            if (entry.directory()) loadDirectory(entry.name());
            else openVideoPreview(entry.name(), index);
        });
        panel.setVisibility(View.INVISIBLE);
        root.addView(browser);
        if (television) browser.back.requestFocus();
        loadDirectory(null);
    }

    private void loadDirectory(String entry) {
        if (directoryPanel == null || operation != null) return;
        FtpDirectoryPanel requester = directoryPanel;
        FtpLibrary.Directory current = requester.current();
        String path = current == null ? null : current.path();
        FtpLibrary.Operation request = new FtpLibrary.Operation();
        operation = request;
        requester.showLoading();
        refreshSource();
        WORKER.execute(() -> {
            try {
                FtpLibrary.Directory result = library.browse(requester.login, path, entry, request);
                main.post(() -> {
                    if (complete(request) && directoryPanel == requester) requester.showDirectory(result);
                });
            } catch (IOException | RuntimeException exception) {
                main.post(() -> {
                    if (complete(request) && directoryPanel == requester) {
                        requester.showError(connectionError(exception));
                    }
                });
            }
        });
    }

    private void closeDirectoryBrowser() {
        if (operation != null) {
            operation.cancel();
            operation = null;
        }
        root.removeView(directoryPanel);
        directoryPanel = null;
        panel.setVisibility(View.VISIBLE);
        if (television) panel.browse.requestFocus();
        refreshSource();
    }

    private void openVideoPreview(String filename, int row) {
        if (preview != null || operation != null || directoryPanel == null || directoryPanel.current() == null) return;
        Settings.Source source = directoryPanel.login.withDirectory(directoryPanel.current().path());
        FtpLibrary.Operation request = new FtpLibrary.Operation();
        FtpVideoPreview view = new FtpVideoPreview(this, filename, television, this::updateAwake);
        boolean restoreMain = player != null && player.getPlaybackState() != Player.STATE_IDLE;
        boolean resumeMain = restoreMain && player.getPlayWhenReady()
                && player.getPlaybackState() != Player.STATE_ENDED;
        // Release the previous decoder while previewing, including on TVs with one hardware decoder.
        if (restoreMain) {
            player.pause();
            player.stop();
        }

        DirectoryPreview opening = new DirectoryPreview(view, request, row, restoreMain, resumeMain);
        preview = opening;
        operation = request;
        directoryPanel.setVisibility(View.INVISIBLE);
        root.addView(view);
        view.back.setOnClickListener(button -> closeVideoPreview(true));
        if (television) view.back.requestFocus();
        if (mediaSession != null) mediaSession.setPlayer(view.player);
        refreshSource();
        updateAwake();

        WORKER.execute(() -> {
            try {
                File file = library.loadPreview(source, filename, request, (bytes, size) ->
                        main.post(() -> {
                            if (preview == opening && operation == request) view.showProgress(bytes, size);
                        }));
                main.post(() -> {
                    if (complete(request) && preview == opening) view.playFile(file, muted);
                });
            } catch (IOException | RuntimeException exception) {
                main.post(() -> {
                    if (complete(request) && preview == opening) {
                        view.showError(getString(R.string.ftp_preview_failed, connectionError(exception)));
                        updateAwake();
                    }
                });
            }
        });
    }

    private void closeVideoPreview(boolean returningToDirectory) {
        DirectoryPreview closing = preview;
        if (closing == null) return;
        preview = null;
        if (operation == closing.request()) {
            operation.cancel();
            operation = null;
        }
        if (mediaSession != null) mediaSession.setPlayer(player);
        closing.view().release();
        root.removeView(closing.view());
        pruneCache();

        directoryPanel.setVisibility(View.VISIBLE);
        if (returningToDirectory) {
            directoryPanel.entries.requestFocus();
            directoryPanel.entries.setSelection(closing.directoryRow());
            if (closing.restoreMain() && player != null) {
                player.prepare();
                player.setPlayWhenReady(closing.resumeMain());
            }
        }
        refreshSource();
        updateAwake();
    }

    private void confirmDirectory() {
        if (directoryPanel == null || operation != null || directoryPanel.current() == null) return;
        Settings.Source selected = directoryPanel.login.withDirectory(directoryPanel.current().path());
        closeDirectoryBrowser();
        panel.selectDirectory(selected);
        saveSettings(true);
    }

    private void confirmClearVideos() {
        if (operation != null && !syncing) return;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.clear_local_videos)
                .setMessage(R.string.clear_local_videos_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.clear_action, (window, action) -> clearLocalVideos())
                .create();
        if (television) {
            dialog.setOnShowListener(window -> {
                Ui.showRemoteFocus(dialog.getButton(AlertDialog.BUTTON_POSITIVE), 8);
                Ui.showRemoteFocus(dialog.getButton(AlertDialog.BUTTON_NEGATIVE), 8);
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();
            });
        }
        dialog.show();
    }

    private void clearLocalVideos() {
        if (operation != null && !syncing) return;
        if (operation != null) operation.cancel();
        main.removeCallbacks(periodicSync);
        FtpLibrary.Operation request = new FtpLibrary.Operation();
        operation = request;
        syncing = false;
        clearing = true;
        capturePlayback();
        if (player != null) {
            player.pause();
            player.stop();
            player.clearMediaItems();
        }
        refreshSource();
        String message = getString(R.string.clearing_local_videos);
        if (panel != null) {
            panel.showStatus("", false);
            panel.showCleanupStatus(message, false);
        }
        screen.showStatus(message, "", -1, true, false);

        WORKER.execute(() -> {
            try {
                boolean removed = library.clearVideos();
                main.post(() -> finishClearVideos(request, true, removed));
            } catch (IOException exception) {
                main.post(() -> finishClearVideos(request, false, false));
            }
        });
    }

    private void finishClearVideos(FtpLibrary.Operation request, boolean clearedCatalog, boolean removed) {
        if (operation != request || isDestroyed()) return;
        if (clearedCatalog) automaticSyncPaused = true;
        if (!complete(request)) return;
        if (clearedCatalog) {
            catalog = FtpLibrary.Catalog.EMPTY;
            resumeVideo = "";
            resumePosition = 0;
            resumePlaying = false;
            screen.showPlaybackError("");
            rebuildQueue(false);
            refreshSource();
        } else {
            bindQueue();
        }
        String message = getString(removed ? R.string.local_videos_cleared
                : clearedCatalog ? R.string.local_videos_partially_cleared : R.string.clear_local_videos_failed);
        status(message, !removed);
        if (panel != null) panel.showCleanupStatus(message, !removed);
    }

    private void startSync() {
        if (operation != null || !config.source().configured()) return;
        if (credentialsUnavailable) {
            openSettings();
            return;
        }
        main.removeCallbacks(periodicSync);
        Settings.Source source = config.source();
        FtpLibrary.Operation request = new FtpLibrary.Operation();
        operation = request;
        syncing = true;
        refreshSource();
        screen.showStatus(getString(R.string.connecting), "", -1, true, false);
        WORKER.execute(() -> {
            try {
                FtpLibrary.Catalog result = library.sync(source, request,
                        (index, count, name, reused, bytes, size) -> main.post(() ->
                                showSyncProgress(request, index, count, name, reused, bytes, size)),
                        (visible, removed) -> main.post(() -> applyDirectoryScan(request, visible, removed)));
                main.post(() -> syncFinished(request, result));
            } catch (IOException | RuntimeException exception) {
                main.post(() -> {
                    if (!complete(request)) return;
                    if (request.cancelled()) status(getString(R.string.sync_cancelled), false);
                    else status(getString(R.string.sync_error, connectionError(exception)), true);
                    pruneCache();
                });
            }
        });
    }

    private void showSyncProgress(FtpLibrary.Operation request, int index, int count, String name,
                                  boolean reused, long bytes, long size) {
        if (operation != request || request.cancelled() || isDestroyed()) return;
        int percent = reused ? 100 : size <= 0 ? -1 : (int) Math.min(100, bytes * 100.0 / size);
        String detail = reused || size <= 0 ? "" : getString(R.string.sync_download_detail,
                Formatter.formatShortFileSize(this, bytes), Formatter.formatShortFileSize(this, size));
        screen.showStatus(getString(reused ? R.string.sync_reuse : R.string.sync_file, index, count, name),
                detail, percent, true, false);
    }

    private void applyDirectoryScan(FtpLibrary.Operation request, FtpLibrary.Catalog visible,
                                    List<FtpLibrary.Video> removed) {
        if (operation != request || isDestroyed()) return;
        catalog = visible;
        rebuildQueue(true);
        refreshSource();
        if (!removed.isEmpty()) {
            String playingFile = currentMediaId();
            FILE_CLEANUP.execute(() -> library.deleteUnreferenced(removed, playingFile));
        }
    }

    private void syncFinished(FtpLibrary.Operation request, FtpLibrary.Catalog result) {
        if (operation != request || isDestroyed()) return;
        automaticSyncPaused = false;
        if (!complete(request)) return;
        catalog = result;
        rebuildQueue(true);
        refreshSource();
        status(getString(R.string.sync_done, queue.size()), false);
        pruneCache();
    }

    private void cancelSync() {
        if (operation == null || !syncing) return;
        operation.cancel();
        refreshSource();
        screen.showStatus(getString(R.string.cancelling), "", -1, true, false);
    }

    private boolean complete(FtpLibrary.Operation request) {
        if (operation != request || isDestroyed()) return false;
        if (syncing && panel != null) panel.showStatus("", false);
        operation = null;
        syncing = false;
        clearing = false;
        refreshSource();
        scheduleSync();
        return true;
    }

    private void scheduleSync() {
        main.removeCallbacks(periodicSync);
        if (player != null && panel == null && operation == null && config.periodicSync()
                && config.source().configured() && !credentialsUnavailable && !automaticSyncPaused) {
            main.postDelayed(periodicSync, TimeUnit.MINUTES.toMillis(config.syncMinutes()));
        }
    }

    private void refreshSource() {
        Settings.Source source = config.source();
        screen.showSource(source, syncing, catalog.sourceId().equals(source.id()) && queue.isEmpty());
        screen.sync.setText(syncing ? R.string.cancel_sync : R.string.sync);
        boolean canSync = source.configured() && (operation == null || (syncing && !operation.cancelled()));
        if (television) {
            screen.sync.setEnabled(source.configured());
            screen.sync.setClickable(canSync);
            screen.sync.setAlpha(canSync ? 1 : 0.55f);
        } else {
            screen.sync.setEnabled(canSync);
        }
        if (panel != null) {
            panel.setBusy(operation != null);
            panel.setCleanupEnabled(operation == null || syncing);
        }
    }

    private void status(String message, boolean error) {
        screen.showStatus(message, "", 0, false, error);
    }

    private Comparator<FtpLibrary.Video> playbackOrder() {
        Comparator<FtpLibrary.Video> byName = Comparator
                .comparing(FtpLibrary.Video::name, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(FtpLibrary.Video::name);
        return config.order() == Settings.Order.DESCENDING ? byName.reversed() : byName;
    }

    private void rebuildQueue(boolean preserveCurrent) {
        List<FtpLibrary.Video> updated = new ArrayList<>();
        if (catalog.sourceId().equals(config.source().id())) {
            updated.addAll(catalog.videos());
        }
        updated.sort(playbackOrder());
        if (updated.equals(queue) && (preserveCurrent || retiringVideo == null)) {
            refreshQueue();
            return;
        }
        capturePlayback();
        String current = currentMediaId();
        int oldIndex = indexOf(queue, current);
        boolean hadQueue = !queue.isEmpty();
        boolean canFinish = !current.isEmpty() && (player == null
                || player.getPlaybackState() == Player.STATE_READY
                || player.getPlaybackState() == Player.STATE_BUFFERING);
        FtpLibrary.Video previous = oldIndex == C.INDEX_UNSET ? retiringVideo : queue.get(oldIndex);
        retiringVideo = preserveCurrent && canFinish && previous != null
                && indexOf(updated, current) == C.INDEX_UNSET ? previous : null;
        queue = List.copyOf(updated);
        Set<String> available = new HashSet<>();
        for (FtpLibrary.Video video : queue) available.add(video.localName());
        failedVideos.retainAll(available);
        List<FtpLibrary.Video> playback = playbackQueue();
        int position = indexOf(playback, current);
        if (position == C.INDEX_UNSET) {
            resumeVideo = "";
            resumePosition = 0;
            if (!hadQueue) resumePlaying = config.autoPlay();
            screen.showPlaybackError("");
        }

        applyPlaybackSettings();
        if (player != null && player.getCurrentMediaItem() != null && position != C.INDEX_UNSET) {
            // ExoPlayer keeps the current media source when only neighboring items change.
            if (player.getPlaybackState() == Player.STATE_ENDED) player.pause();
            int playingIndex = player.getCurrentMediaItemIndex();
            replaceNeighbors(playingIndex + 1, player.getMediaItemCount(),
                    playback.subList(position + 1, playback.size()));
            replaceNeighbors(0, playingIndex, playback.subList(0, position));
            refreshQueue();
        } else {
            bindQueue();
        }
    }

    private List<FtpLibrary.Video> playbackQueue() {
        if (retiringVideo == null) return queue;
        List<FtpLibrary.Video> playback = new ArrayList<>(queue);
        Comparator<FtpLibrary.Video> order = playbackOrder();
        int position = 0;
        while (position < queue.size() && order.compare(queue.get(position), retiringVideo) < 0) {
            position++;
        }
        playback.add(position, retiringVideo);
        return playback;
    }

    @OptIn(markerClass = UnstableApi.class)
    private void replaceNeighbors(int start, int end, List<FtpLibrary.Video> wanted) {
        int first = 0;
        int last = wanted.size();
        while (start < end && first < last
                && player.getMediaItemAt(start).mediaId.equals(wanted.get(first).localName())) {
            start++;
            first++;
        }
        while (start < end && first < last
                && player.getMediaItemAt(end - 1).mediaId.equals(wanted.get(last - 1).localName())) {
            end--;
            last--;
        }
        if (start != end || first != last) {
            player.replaceMediaItems(start, end, mediaItems(wanted.subList(first, last)));
        }
    }

    private List<MediaItem> mediaItems(List<FtpLibrary.Video> videos) {
        List<MediaItem> items = new ArrayList<>(videos.size());
        for (FtpLibrary.Video video : videos) {
            items.add(new MediaItem.Builder().setMediaId(video.localName())
                    .setUri(Uri.fromFile(library.file(video)))
                    .setMediaMetadata(new MediaMetadata.Builder().setTitle(video.name()).build())
                    .build());
        }
        return items;
    }

    private void bindQueue() {
        if (player != null) {
            List<FtpLibrary.Video> playback = playbackQueue();
            if (playback.isEmpty()) {
                player.stop();
                player.clearMediaItems();
            } else {
                List<MediaItem> items = mediaItems(playback);
                int index = indexOf(playback, resumeVideo);
                if (index == C.INDEX_UNSET) {
                    player.setMediaItems(items);
                    player.seekToDefaultPosition();
                } else {
                    player.setMediaItems(items, index, resumePosition);
                }
                player.prepare();
                player.setPlayWhenReady(resumePlaying);
            }
        }
        refreshQueue();
    }

    private void removeFinishedVideo() {
        if (clearing || player == null || retiringVideo == null) return;
        FtpLibrary.Video finished = retiringVideo;
        String id = finished.localName();
        boolean stillCurrent = id.equals(currentMediaId());
        if (stillCurrent && player.getPlaybackState() != Player.STATE_ENDED
                && player.getPlayerError() == null) return;

        retiringVideo = null;
        if (stillCurrent) player.pause();
        int position = playerIndexOf(id);
        if (position != C.INDEX_UNSET) player.removeMediaItem(position);
        applyPlaybackSettings();
        refreshQueue();
        String playingFile = currentMediaId();
        FILE_CLEANUP.execute(() -> library.deleteUnreferenced(List.of(finished), playingFile));
        pruneCache();
    }

    private void pruneCache() {
        FtpLibrary.Catalog visible = catalog;
        String playingFile = currentMediaId();
        WORKER.execute(() -> library.prune(visible, playingFile));
    }

    private void capturePlayback() {
        if (player == null || player.getCurrentMediaItem() == null) return;
        resumeVideo = player.getCurrentMediaItem().mediaId;
        resumePosition = player.getCurrentPosition();
        resumePlaying = player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED
                && player.getPlayerError() == null;
        speed = player.getPlaybackParameters().speed;
    }

    private String currentMediaId() {
        if (player == null) return resumeVideo;
        MediaItem current = player.getCurrentMediaItem();
        return current == null ? "" : current.mediaId;
    }

    private static int indexOf(List<FtpLibrary.Video> videos, String mediaId) {
        for (int index = 0; index < videos.size(); index++) {
            if (videos.get(index).localName().equals(mediaId)) return index;
        }
        return C.INDEX_UNSET;
    }

    private int playerIndexOf(String mediaId) {
        for (int index = 0; index < player.getMediaItemCount(); index++) {
            if (player.getMediaItemAt(index).mediaId.equals(mediaId)) return index;
        }
        return C.INDEX_UNSET;
    }

    private void refreshQueue() {
        String id = currentMediaId();
        FtpLibrary.Video finishing = retiringVideo != null && retiringVideo.localName().equals(id)
                ? retiringVideo : null;
        screen.showQueue(queue, indexOf(queue, id), finishing, failedVideos, fullscreen);
    }

    private void selectVideo(int index) {
        if (player == null || index < 0 || index >= queue.size()) return;
        String id = queue.get(index).localName();
        int position = playerIndexOf(id);
        if (position == C.INDEX_UNSET) return;
        failedVideos.remove(id);
        screen.showPlaybackError("");
        player.seekToDefaultPosition(position);
        if (player.getPlaybackState() == Player.STATE_IDLE) player.prepare();
        player.play();
        refreshQueue();
    }

    private void applyPlaybackSettings() {
        if (player == null) return;
        int repeatMode = switch (config.repeat()) {
            case ALL -> Player.REPEAT_MODE_ALL;
            case ONE -> Player.REPEAT_MODE_ONE;
            case OFF -> Player.REPEAT_MODE_OFF;
        };
        if (retiringVideo != null) {
            if (queue.isEmpty()) repeatMode = Player.REPEAT_MODE_OFF;
            else if (repeatMode == Player.REPEAT_MODE_ONE) repeatMode = Player.REPEAT_MODE_ALL;
        }
        player.setRepeatMode(repeatMode);
        player.setShuffleModeEnabled(config.order() == Settings.Order.SHUFFLE
                && (retiringVideo == null || config.repeat() != Settings.Repeat.ONE));
        updateAwake();
    }

    private void handleVideoError() {
        if (player == null || player.getCurrentMediaItem() == null) return;
        ExoPlayer current = player;
        MediaItem item = current.getCurrentMediaItem();
        failedVideos.add(item.mediaId);
        refreshQueue();
        int next = nextPlayable(current);
        screen.showPlaybackError(getString(next == C.INDEX_UNSET ? R.string.playback_error
                : R.string.playback_skipped, item.mediaMetadata.title));
        if (next == C.INDEX_UNSET) return;
        main.post(() -> {
            if (player != current || player.getPlayerError() == null
                    || player.getCurrentMediaItem() != item) return;
            player.seekToDefaultPosition(next);
            player.prepare();
        });
    }

    private int nextPlayable(ExoPlayer current) {
        if (config.repeat() == Settings.Repeat.ONE) return C.INDEX_UNSET;
        Timeline timeline = current.getCurrentTimeline();
        int index = current.getCurrentMediaItemIndex();
        int repeatMode = current.getRepeatMode();
        for (int attempts = 0; attempts < timeline.getWindowCount() - 1; attempts++) {
            index = timeline.getNextWindowIndex(index, repeatMode, current.getShuffleModeEnabled());
            if (index == C.INDEX_UNSET) break;
            if (!failedVideos.contains(current.getMediaItemAt(index).mediaId)) return index;
        }
        return C.INDEX_UNSET;
    }

    private void updateMute() {
        if (player != null) player.setVolume(muted ? 0 : 1);
        screen.mute.setText(muted ? R.string.unmute : R.string.mute);
    }

    private void updateAwake() {
        Player activePlayer = preview == null ? player : preview.view().player;
        boolean active = (preview != null && operation == preview.request())
                || (activePlayer != null && activePlayer.getPlayWhenReady()
                && (activePlayer.getPlaybackState() == Player.STATE_READY
                || activePlayer.getPlaybackState() == Player.STATE_BUFFERING));
        if (config.stayAwake() && active) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @OptIn(markerClass = UnstableApi.class)
    private void setFullscreen(boolean enabled) {
        fullscreen = enabled;
        screen.arrange(enabled);
        screen.playerView.setFullscreenButtonState(enabled);
        if (television) screen.setRemoteControls(false, enabled, true);
        WindowInsetsControllerCompat insets = WindowCompat.getInsetsController(getWindow(), root);
        insets.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        if (enabled) insets.hide(WindowInsetsCompat.Type.systemBars());
        else insets.show(WindowInsetsCompat.Type.systemBars());
        if (!television) {
            setRequestedOrientation(enabled ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        }
        ViewCompat.requestApplyInsets(root);
    }

    private String connectionError(Exception exception) {
        if (exception instanceof FtpLibrary.Failure) return exception.getMessage();
        if (exception instanceof UnknownHostException) return getString(R.string.dns_error);
        if (exception instanceof SocketTimeoutException) return getString(R.string.timeout_error);
        if (exception instanceof ConnectException || exception instanceof NoRouteToHostException) {
            return getString(R.string.connection_refused);
        }
        return getString(R.string.transfer_error);
    }
}
