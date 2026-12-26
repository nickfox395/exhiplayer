package com.exhiplayer.app;

import android.content.Context;
import android.util.AtomicFile;

import org.apache.commons.net.ftp.FTP;
import org.apache.commons.net.ftp.FTPClient;
import org.apache.commons.net.ftp.FTPFile;
import org.apache.commons.net.ftp.FTPReply;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class FtpLibrary {
    private static final int TIMEOUT = 12_000;
    private static final Object MANIFEST_LOCK = new Object();
    private static final Set<String> VIDEO_EXTENSIONS = Set.of(
            "mp4", "m4v", "mkv", "webm", "mov", "3gp", "ts", "m2ts", "mpeg", "mpg", "flv", "avi");

    record Video(String name, String localName, long size, long modified) {}
    record Catalog(String sourceId, List<Video> videos) {
        static final Catalog EMPTY = new Catalog("", List.of());
    }
    record CacheState(Catalog catalog, Catalog pending, boolean automaticSyncPaused) {
        static final CacheState EMPTY = new CacheState(Catalog.EMPTY, Catalog.EMPTY, false);
    }
    record Directory(String path, List<String> children, List<String> videos) {
        boolean isRoot() {
            return "/".equals(path) || "\\".equals(path) || path.matches("[a-zA-Z]:[/\\\\]?");
        }
    }
    private record Listing(FTPFile[] files, boolean usedList) {}
    private record RemoteVideo(String name, long size, long modified) {}

    interface Progress {
        void update(int index, int count, String name, boolean reused, long bytes, long size);
    }

    interface QueueUpdate {
        void update(Catalog catalog, List<Video> removed);
    }

    static final class Operation {
        private volatile boolean cancelled;

        void cancel() {
            cancelled = true;
        }

        boolean cancelled() {
            return cancelled;
        }

        void check() throws InterruptedIOException {
            if (cancelled || Thread.currentThread().isInterrupted()) {
                throw new InterruptedIOException("Cancelled");
            }
        }
    }

    static class Failure extends IOException {
        Failure(String message) {
            super(message);
        }
    }

    private static final class IncompleteDownload extends Failure {
        IncompleteDownload(RemoteVideo remote, long length) {
            super("文件大小不匹配（收到 " + length + " / " + remote.size()
                    + " 字节）· " + remote.name());
        }
    }

    private final File videos;
    private final File previews;
    private final AtomicFile manifest;

    FtpLibrary(Context context) {
        videos = new File(context.getFilesDir(), "ftp-videos");
        previews = new File(context.getCacheDir(), "ftp-previews");
        manifest = new AtomicFile(new File(context.getFilesDir(), "ftp-catalog.json"));
    }

    File file(Video video) {
        return new File(videos, video.localName());
    }

    CacheState loadState() {
        synchronized (MANIFEST_LOCK) {
            try {
                JSONObject json = new JSONObject(new String(manifest.readFully(), StandardCharsets.UTF_8));
                return new CacheState(readCatalog(json), readCatalog(json.optJSONObject("pending")),
                        json.optBoolean("automaticSyncPaused"));
            } catch (IOException | JSONException exception) {
                return CacheState.EMPTY;
            }
        }
    }

    private Catalog readCatalog(JSONObject json) throws JSONException {
        if (json == null) return Catalog.EMPTY;
        JSONArray entries = json.getJSONArray("videos");
        List<Video> available = new ArrayList<>();
        for (int index = 0; index < entries.length(); index++) {
            JSONObject entry = entries.getJSONObject(index);
            String local = entry.getString("local");
            if (!local.matches("[0-9a-f-]{36}\\.video")) continue;
            Video video = new Video(entry.getString("name"), local,
                    entry.getLong("size"), entry.getLong("modified"));
            File stored = file(video);
            if (stored.isFile() && stored.length() == video.size()) available.add(video);
        }
        return new Catalog(json.getString("source"), List.copyOf(available));
    }

    Directory browse(Settings.Source login, String currentPath, String entry, Operation operation)
            throws IOException {
        FTPClient ftp = logIn(login, operation);
        try {
            if (currentPath != null) changeDirectory(ftp, currentPath);
            operation.check();
            if ("..".equals(entry)) {
                if (!ftp.changeToParentDirectory() && !ftp.changeWorkingDirectory("..")) {
                    throw new Failure("无法打开上一级目录（" + ftp.getReplyCode() + "）。");
                }
            } else if (entry != null) {
                changeDirectory(ftp, entry);
            }
            operation.check();
            String path = ftp.printWorkingDirectory();
            if (!isFtpArgument(path)) throw new Failure("FTP 服务器没有返回可用的目录路径。");
            Set<String> folders = new HashSet<>();
            Set<String> videosInDirectory = new HashSet<>();
            for (FTPFile file : readListing(ftp, operation).files()) {
                if (file == null) continue;
                String name = file.getName();
                if (!isEntryName(name)) continue;
                if (file.isDirectory()) folders.add(name);
                else if (isVideo(file)) videosInDirectory.add(name);
            }
            return new Directory(path, sortedNames(folders), sortedNames(videosInDirectory));
        } finally {
            disconnect(ftp);
        }
    }

    private static List<String> sortedNames(Set<String> names) {
        List<String> sorted = new ArrayList<>(names);
        sorted.sort(String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder()));
        return List.copyOf(sorted);
    }

    File loadPreview(Settings.Source source, String name, Operation operation,
                     FileProgress progress) throws IOException {
        operation.check();
        if (!isEntryName(name)) throw new Failure("无效的视频文件名。");
        CacheState cache = loadState();
        String sourceId = source.id();
        Map<String, Video> published = videosByName(cache.catalog(), sourceId);
        Map<String, Video> pending = videosByName(cache.pending(), sourceId);
        FTPClient ftp = logIn(source, operation);
        try {
            changeDirectory(ftp, source.directory());
            for (RemoteVideo remote : list(ftp, operation)) {
                if (remote.name().equals(name)) {
                    Video video = reusableVideo(remote, pending, published);
                    if (video == null) {
                        video = downloadAndRemember(ftp, remote, cache, sourceId, pending, operation, progress);
                    }
                    return file(video);
                }
            }
            throw new Failure("此视频已不在当前 FTP 目录中。");
        } finally {
            disconnect(ftp);
        }
    }

    Catalog sync(Settings.Source source, Operation operation, Progress progress,
                 QueueUpdate queueUpdate) throws IOException {
        CacheState cache = loadState();
        String sourceId = source.id();
        Map<String, Video> published = videosByName(cache.catalog(), sourceId);
        Map<String, Video> pending = videosByName(cache.pending(), sourceId);

        FTPClient ftp = logIn(source, operation);
        List<Video> result = new ArrayList<>();
        try {
            changeDirectory(ftp, source.directory());
            List<RemoteVideo> remoteVideos = list(ftp, operation);
            operation.check();
            Set<String> available = new HashSet<>();
            for (RemoteVideo remote : remoteVideos) available.add(remote.name());
            List<Video> removed = new ArrayList<>();
            removeMissing(published, available, removed);
            removeMissing(pending, available, removed);
            if (!removed.isEmpty()) {
                Catalog visible = sourceId.equals(cache.catalog().sourceId())
                        ? new Catalog(sourceId, List.copyOf(published.values())) : cache.catalog();
                cache = new CacheState(visible, new Catalog(sourceId, List.copyOf(pending.values())),
                        cache.automaticSyncPaused());
                save(cache);
                queueUpdate.update(visible, List.copyOf(removed));
            }

            for (int index = 0; index < remoteVideos.size(); index++) {
                operation.check();
                RemoteVideo remote = remoteVideos.get(index);
                Video cached = reusableVideo(remote, pending, published);
                int number = index + 1;
                int count = remoteVideos.size();
                if (cached != null) {
                    progress.update(number, count, remote.name(), true, cached.size(), cached.size());
                } else {
                    cached = downloadAndRemember(ftp, remote, cache, sourceId, pending, operation,
                            (bytes, size) -> progress.update(number, count, remote.name(), false, bytes, size));
                }
                result.add(cached);
                if (!published.containsKey(cached.name())) {
                    // New videos are ready to play even while the rest of the directory is downloading.
                    published.put(cached.name(), cached);
                    pending.remove(cached.name());
                    Catalog visible = new Catalog(sourceId, List.copyOf(published.values()));
                    cache = new CacheState(visible, new Catalog(sourceId, List.copyOf(pending.values())),
                            cache.automaticSyncPaused());
                    save(cache);
                    queueUpdate.update(visible, List.of());
                }
            }
            operation.check();
            Catalog catalog = new Catalog(sourceId, List.copyOf(result));
            save(new CacheState(catalog, Catalog.EMPTY, false));
            return catalog;
        } finally {
            disconnect(ftp);
        }
    }

    private static void removeMissing(Map<String, Video> videos, Set<String> available, List<Video> removed) {
        Iterator<Video> entries = videos.values().iterator();
        while (entries.hasNext()) {
            Video video = entries.next();
            if (!available.contains(video.name())) {
                removed.add(video);
                entries.remove();
            }
        }
    }

    private static Map<String, Video> videosByName(Catalog catalog, String sourceId) {
        Map<String, Video> byName = new LinkedHashMap<>();
        if (sourceId.equals(catalog.sourceId())) {
            for (Video video : catalog.videos()) byName.put(video.name(), video);
        }
        return byName;
    }

    private static Video reusableVideo(RemoteVideo remote, Map<String, Video> pending, Map<String, Video> published) {
        Video candidate = pending.get(remote.name());
        if (sameFile(remote, candidate)) return candidate;
        candidate = published.get(remote.name());
        return sameFile(remote, candidate) ? candidate : null;
    }

    private static boolean sameFile(RemoteVideo remote, Video cached) {
        return cached != null && remote.size() == cached.size()
                && (remote.modified() <= 0 || remote.modified() == cached.modified());
    }

    private Video downloadAndRemember(FTPClient ftp, RemoteVideo remote, CacheState cache, String sourceId,
                                      Map<String, Video> pending, Operation operation, FileProgress progress)
            throws IOException {
        if (!videos.isDirectory() && !videos.mkdirs()) {
            throw new Failure("无法创建本地视频目录。");
        }
        File destination = new File(videos, UUID.randomUUID() + ".video");
        boolean recorded = false;
        try {
            downloadWithRetry(ftp, remote, destination, operation, progress);
            operation.check();
            Video video = new Video(remote.name(), destination.getName(), destination.length(), remote.modified());
            pending.put(video.name(), video);
            Catalog staged = new Catalog(sourceId, List.copyOf(pending.values()));
            save(new CacheState(cache.catalog(), staged, cache.automaticSyncPaused()));
            recorded = true;
            return video;
        } finally {
            if (!recorded) destination.delete();
        }
    }

    void prune(Catalog visible, String playingFile) {
        Set<String> names = retainedFiles(loadState());
        for (Video video : visible.videos()) names.add(video.localName());
        names.add(playingFile);
        File[] files = videos.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.isFile() && !names.contains(file.getName())) file.delete();
        }
    }

    void deleteUnreferenced(List<Video> removed, String playingFile) {
        synchronized (MANIFEST_LOCK) {
            Set<String> retained = retainedFiles(loadState());
            retained.add(playingFile);
            for (Video video : removed) {
                if (!retained.contains(video.localName())) file(video).delete();
            }
        }
    }

    private static Set<String> retainedFiles(CacheState cache) {
        Set<String> names = new HashSet<>();
        for (Video video : cache.catalog().videos()) names.add(video.localName());
        for (Video video : cache.pending().videos()) names.add(video.localName());
        return names;
    }

    boolean clearVideos() throws IOException {
        save(new CacheState(Catalog.EMPTY, Catalog.EMPTY, true));
        boolean videosRemoved = deleteFiles(videos);
        boolean previewsRemoved = deleteFiles(previews);
        return videosRemoved && previewsRemoved;
    }

    private static boolean deleteFiles(File folder) {
        File[] files = folder.listFiles();
        if (files == null) return !folder.exists();
        boolean success = true;
        for (File file : files) {
            if (file.isFile() && !file.delete() && file.exists()) success = false;
        }
        return success;
    }

    private static FTPClient logIn(Settings.Source source, Operation operation) throws IOException {
        operation.check();
        FTPClient ftp = new FTPClient();
        ftp.setConnectTimeout(TIMEOUT);
        ftp.setDefaultTimeout(TIMEOUT);
        ftp.setDataTimeout(Duration.ofMillis(TIMEOUT));
        ftp.setControlKeepAliveTimeout(Duration.ofSeconds(25));
        ftp.setBufferSize(64 * 1024);
        ftp.setControlEncoding(source.encoding());
        boolean connected = false;
        try {
            ftp.connect(source.host(), source.port());
            operation.check();
            if (!FTPReply.isPositiveCompletion(ftp.getReplyCode())) {
                throw new Failure("FTP 服务器拒绝连接（" + ftp.getReplyCode() + "）。");
            }
            if (!ftp.login(source.username(), source.password())) {
                throw new Failure("FTP 登录失败，请检查用户名和密码（" + ftp.getReplyCode() + "）。");
            }
            ftp.enterLocalPassiveMode();
            if (!ftp.setFileType(FTP.BINARY_FILE_TYPE)) {
                throw new Failure("FTP 服务器拒绝二进制传输。");
            }
            // Request UTF-8 from servers that require an explicit opt-in.
            if ("UTF-8".equals(source.encoding())) ftp.sendCommand("OPTS", "UTF8 ON");
            operation.check();
            connected = true;
            return ftp;
        } finally {
            if (!connected) disconnect(ftp);
        }
    }

    private static void changeDirectory(FTPClient ftp, String directory) throws IOException {
        if (!isFtpArgument(directory) || !ftp.changeWorkingDirectory(directory)) {
            throw new Failure("无法打开 FTP 目录，请检查路径和读取权限（" + ftp.getReplyCode() + "）。");
        }
    }

    private static boolean isFtpArgument(String value) {
        if (value == null || value.isEmpty()) return false;
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (character == '\r' || character == '\n' || character == '\0') return false;
        }
        return true;
    }

    private static boolean isEntryName(String name) {
        return isFtpArgument(name) && !name.contains("/") && !".".equals(name) && !"..".equals(name);
    }

    private static boolean isVideo(FTPFile file) {
        String name = file.getName();
        if (!file.isFile() || file.getSize() == 0 || !isEntryName(name)) return false;
        int dot = name.lastIndexOf('.');
        return dot >= 0 && VIDEO_EXTENSIONS.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    private static Listing readListing(FTPClient ftp, Operation operation) throws IOException {
        operation.check();
        FTPFile[] files = ftp.mlistDir();
        operation.check();
        boolean usedList = !FTPReply.isPositiveCompletion(ftp.getReplyCode());
        if (usedList) files = ftp.listFiles();
        if (!FTPReply.isPositiveCompletion(ftp.getReplyCode())) {
            throw new Failure("无法读取 FTP 文件列表（" + ftp.getReplyCode() + "）。");
        }
        operation.check();
        return new Listing(files, usedList);
    }

    private static List<RemoteVideo> list(FTPClient ftp, Operation operation) throws IOException {
        Listing listing = readListing(ftp, operation);
        boolean preciseMtime = listing.usedList() && ftp.hasFeature("MDTM");
        Map<String, RemoteVideo> entries = new LinkedHashMap<>();
        for (FTPFile file : listing.files()) {
            if (file == null || !isVideo(file)) continue;
            String name = file.getName();
            Date timestamp = file.getTimestamp() == null ? null : file.getTimestamp().getTime();
            long modified = timestamp == null ? 0 : timestamp.getTime();
            if (preciseMtime || modified <= 0) {
                operation.check();
                Instant timestampFromServer = ftp.mdtmInstant(name);
                if (timestampFromServer != null) modified = timestampFromServer.toEpochMilli();
            }
            entries.putIfAbsent(name, new RemoteVideo(name, file.getSize(), modified));
        }
        return new ArrayList<>(entries.values());
    }

    interface FileProgress {
        void update(long bytes, long size);
    }

    private void downloadWithRetry(FTPClient ftp, RemoteVideo remote, File destination, Operation operation,
                                    FileProgress progress) throws IOException {
        operation.check();
        progress.update(0, remote.size());
        try {
            download(ftp, remote, destination, operation, progress);
        } catch (IncompleteDownload exception) {
            operation.check();
            progress.update(0, remote.size());
            download(ftp, remote, destination, operation, progress);
        }
    }

    private void download(FTPClient ftp, RemoteVideo remote, File destination, Operation operation,
                          FileProgress progress) throws IOException {
        File directory = destination.getParentFile();
        if (remote.size() > directory.getUsableSpace()) {
            throw new Failure("本地空间不足，无法下载 " + remote.name() + "。");
        }
        File partial = new File(directory, destination.getName() + ".part");
        try {
            try (FileOutputStream stream = new FileOutputStream(partial);
                 BufferedOutputStream buffer = new BufferedOutputStream(stream, 64 * 1024)) {
                OutputStream sink = new OutputStream() {
                    private long bytes;
                    private long lastUpdate;

                    @Override
                    public void write(int value) throws IOException {
                        operation.check();
                        buffer.write(value);
                        bytes++;
                    }

                    @Override
                    public void write(byte[] data, int offset, int length) throws IOException {
                        operation.check();
                        buffer.write(data, offset, length);
                        bytes += length;
                        long now = android.os.SystemClock.elapsedRealtime();
                        if (now - lastUpdate >= 250) {
                            progress.update(bytes, remote.size());
                            lastUpdate = now;
                        }
                    }
                };
                if (!ftp.retrieveFile(remote.name(), sink)) {
                    throw new Failure("无法下载 " + remote.name() + "（" + ftp.getReplyCode() + "）。");
                }
                operation.check();
                buffer.flush();
                stream.getFD().sync();
            }
            long length = partial.length();
            if (length == 0 || (remote.size() >= 0 && length != remote.size())) {
                throw new IncompleteDownload(remote, length);
            }
            if (!partial.renameTo(destination)) {
                throw new Failure("无法保存本地视频 · " + remote.name());
            }
            progress.update(length, remote.size());
        } finally {
            if (partial.exists()) partial.delete();
        }
    }

    private void save(CacheState cache) throws IOException {
        JSONObject json;
        try {
            json = serializeCatalog(cache.catalog());
            json.put("pending", serializeCatalog(cache.pending()));
            json.put("automaticSyncPaused", cache.automaticSyncPaused());
        } catch (JSONException exception) {
            throw new IOException(exception);
        }

        synchronized (MANIFEST_LOCK) {
            FileOutputStream stream = manifest.startWrite();
            try {
                stream.write(json.toString().getBytes(StandardCharsets.UTF_8));
                stream.getFD().sync();
                manifest.finishWrite(stream);
            } catch (IOException exception) {
                manifest.failWrite(stream);
                throw exception;
            }
        }
    }

    private static JSONObject serializeCatalog(Catalog catalog) throws JSONException {
        JSONObject json = new JSONObject();
        json.put("source", catalog.sourceId());
        JSONArray entries = new JSONArray();
        for (Video video : catalog.videos()) {
            JSONObject entry = new JSONObject();
            entry.put("name", video.name());
            entry.put("local", video.localName());
            entry.put("size", video.size());
            entry.put("modified", video.modified());
            entries.put(entry);
        }
        return json.put("videos", entries);
    }

    private static void disconnect(FTPClient ftp) {
        if (!ftp.isConnected()) return;
        try {
            ftp.disconnect();
        } catch (IOException ignored) {
            // The socket may already have been closed by the server.
        }
    }
}
