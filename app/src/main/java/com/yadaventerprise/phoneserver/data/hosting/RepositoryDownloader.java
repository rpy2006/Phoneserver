package com.yadaventerprise.phoneserver.data.hosting;

import com.yadaventerprise.phoneserver.data.storage.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Streams a GitHub repository ZIP with size caps, redirect pinning and cancellation. */
public final class RepositoryDownloader {

    public static final long MAX_DOWNLOAD_BYTES = 64L * 1024L * 1024L;
    private static final int BUFFER_BYTES = 32 * 1024;
    private static final int MAX_REDIRECTS = 5;

    public interface Progress {
        void onProgress(long received, long total);
    }

    public interface CancelFlag {
        boolean isCancelled();
    }

    private RepositoryDownloader() {
    }

    public static File download(String urlString, File destination, String token,
                                Progress progress, CancelFlag cancel)
            throws GitRepositoryManager.RepoException, IOException {
        if (cancel != null && cancel.isCancelled()) throw new CancelledException();
        URL url;
        try {
            url = new URL(urlString);
        } catch (Exception e) {
            throw new GitRepositoryManager.RepoException("Invalid download URL");
        }
        File tmp = AtomicFile.tempFile(destination, "github");
        long received = 0L;
        try {
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                if (cancel != null && cancel.isCancelled()) throw new CancelledException();
                HttpURLConnection conn = GitRepositoryManager.open(url, token, false);
                try {
                    int code = conn.getResponseCode();
                    if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                        String location = conn.getHeaderField("Location");
                        if (location == null || location.isEmpty()) {
                            throw new GitRepositoryManager.RepoException("Redirect without target");
                        }
                        URL next = new URL(url, location);
                        String host = next.getHost() == null ? "" : next.getHost().toLowerCase(java.util.Locale.US);
                        if (!GitRepositoryManager.DOWNLOAD_HOST.equals(host)
                                && !GitRepositoryManager.API_HOST.equals(host)) {
                            throw new GitRepositoryManager.RepoException(
                                    "Refusing redirect to a non-GitHub host");
                        }
                        url = next;
                        continue;
                    }
                    if (code < 200 || code >= 300) {
                        throw GitRepositoryManager.errorForStatus(code, "Repository download");
                    }
                    long total = conn.getContentLengthLong();
                    if (total > MAX_DOWNLOAD_BYTES) {
                        throw new GitRepositoryManager.RepoException(
                                "Repository archive exceeds the 64 MB download limit");
                    }
                    try (InputStream in = conn.getInputStream();
                         OutputStream out = new FileOutputStream(tmp)) {
                        byte[] buf = new byte[BUFFER_BYTES];
                        int n;
                        while ((n = in.read(buf)) != -1) {
                            if (cancel != null && cancel.isCancelled()) throw new CancelledException();
                            received += n;
                            if (received > MAX_DOWNLOAD_BYTES) {
                                throw new GitRepositoryManager.RepoException(
                                        "Repository archive exceeds the 64 MB download limit");
                            }
                            out.write(buf, 0, n);
                            if (progress != null) progress.onProgress(received, total);
                        }
                        out.flush();
                    }
                    if (received == 0) {
                        throw new GitRepositoryManager.RepoException("Empty repository archive");
                    }
                    AtomicFile.publish(tmp, destination);
                    return destination;
                } finally {
                    conn.disconnect();
                }
            }
            throw new GitRepositoryManager.RepoException("Too many GitHub redirects");
        } catch (GitRepositoryManager.RepoException | CancelledException e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw e;
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw e;
        }
    }

    /** Thrown when the user cancels an in-flight download or extraction. */
    public static final class CancelledException extends IOException {
        public CancelledException() {
            super("Deployment cancelled");
        }
    }
}
