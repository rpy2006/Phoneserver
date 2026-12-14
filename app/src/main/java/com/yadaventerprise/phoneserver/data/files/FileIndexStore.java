package com.yadaventerprise.phoneserver.data.files;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.database.Records;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.storage.FileStore;
import com.yadaventerprise.phoneserver.data.storage.ProjectStore;
import com.yadaventerprise.phoneserver.util.FileTypeUtils;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Small JSON-backed index for file name/metadata search and bounded content search.
 * It scans on demand (no background service) so it stays predictable and safe.
 */
public final class FileIndexStore {
    public static final int MAX_CONTENT_BYTES = 256 * 1024; // only index content for small text-like files
    public static final int MAX_RESULTS = 200;

    public static class Entry {
        public String source;      // "public" or "project"
        public String projectId;   // for project files
        public String fileId;      // for project files
        public String name;
        public String path;        // relative display path
        public long size;
        public long modified;
        public String kind;        // image/video/audio/document/text/other
        public String snippet;     // matched context (optional)
    }
    public static class Result {
        public final List<Entry> entries = new ArrayList<Entry>();
        public int scanned;
        public long indexedBytes;
        public boolean contentIndexed;
        public String query;
    }

    private static volatile FileIndexStore instance;
    private final File indexFile;
    private final Object lock = new Object();

    private FileIndexStore(Context context) {
        indexFile = new File(SecurityPaths.fileManagementDir(context), "file-index.json");
    }

    public static FileIndexStore get(Context context) {
        if (instance == null) {
            synchronized (FileIndexStore.class) {
                if (instance == null) instance = new FileIndexStore(context.getApplicationContext());
            }
        }
        return instance;
    }

    public Result search(Context context, String query, boolean includeContent) {
        Result r = new Result();
        r.query = query == null ? "" : query.trim();
        String q = r.query.toLowerCase(Locale.US);
        List<Entry> all = load();
        if (all.isEmpty()) {
            all = rebuild(context, includeContent);
        }
        r.scanned = all.size();
        r.contentIndexed = includeContent;
        for (Entry e : all) {
            r.indexedBytes += Math.max(0, e.size);
            if (q.isEmpty()) {
                if (r.entries.size() < MAX_RESULTS) r.entries.add(e);
                continue;
            }
            String hay = ((e.name == null ? "" : e.name) + "\n" + (e.path == null ? "" : e.path)).toLowerCase(Locale.US);
            boolean match = hay.contains(q);
            String snippet = null;
            if (!match && includeContent && isContentSearchable(e)) {
                snippet = contentSnippet(resolveFile(context, e), q);
                match = snippet != null;
            }
            if (match) {
                Entry copy = copy(e);
                copy.snippet = snippet;
                r.entries.add(copy);
                if (r.entries.size() >= MAX_RESULTS) break;
            }
        }
        return r;
    }

    public Result rebuildAndSearch(Context context, String query, boolean includeContent) {
        rebuild(context, includeContent);
        return search(context, query, includeContent);
    }

    public synchronized List<Entry> rebuild(Context context, boolean includeContent) {
        List<Entry> out = new ArrayList<Entry>();
        // public files
        File root = ContentStore.getPublicFilesDir(context);
        scanPublic(root, root, out, includeContent);
        // project files
        try {
            List<Records.ProjectRecord> projects = ProjectStore.list(context);
            for (Records.ProjectRecord p : projects) {
                if (p == null || p.id == null) continue;
                try {
                    List<Records.FileRecord> files = FileStore.listAll(context, p.id);
                    for (Records.FileRecord fr : files) {
                        if (fr == null) continue;
                        Entry e = new Entry();
                        e.source = "project";
                        e.projectId = p.id;
                        e.fileId = fr.id;
                        e.name = fr.originalName == null ? "" : fr.originalName;
                        String folder = fr.folderPath == null ? "" : fr.folderPath.trim();
                        e.path = folder.isEmpty() ? e.name : folder + "/" + e.name;
                        e.size = fr.sizeBytes;
                        e.modified = fr.updatedAt > 0 ? fr.updatedAt : fr.createdAt;
                        e.kind = kindOf(e.name);
                        out.add(e);
                    }
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        sort(out);
        save(out);
        return out;
    }

    private void scanPublic(File root, File dir, List<Entry> out, boolean includeContent) {
        File[] children = dir == null ? null : dir.listFiles();
        if (children == null) return;
        for (File f : children) {
            if (f == null) continue;
            String name = f.getName();
            if (name == null || name.startsWith(".")) continue;
            if (f.isDirectory()) {
                scanPublic(root, f, out, includeContent);
                continue;
            }
            if (!f.isFile()) continue;
            Entry e = new Entry();
            e.source = "public";
            e.name = name;
            e.path = rel(root, f);
            e.size = f.length();
            e.modified = f.lastModified();
            e.kind = kindOf(name);
            out.add(e);
        }
    }

    private static String rel(File root, File f) {
        try {
            String rp = root.getAbsolutePath();
            String fp = f.getAbsolutePath();
            if (fp.startsWith(rp)) {
                String r = fp.substring(rp.length()).replace(File.separatorChar, '/');
                if (r.startsWith("/")) r = r.substring(1);
                return r;
            }
        } catch (Exception ignored) {}
        return f.getName();
    }

    private static void sort(List<Entry> out) {
        Collections.sort(out, new Comparator<Entry>() {
            @Override public int compare(Entry a, Entry b) {
                long ma = a == null ? 0 : a.modified;
                long mb = b == null ? 0 : b.modified;
                if (ma > mb) return -1;
                if (ma < mb) return 1;
                String na = a == null || a.name == null ? "" : a.name;
                String nb = b == null || b.name == null ? "" : b.name;
                return na.compareToIgnoreCase(nb);
            }
        });
    }

    private List<Entry> load() {
        synchronized (lock) {
            try {
                JSONArray arr = JsonStorage.readJsonArray(indexFile);
                List<Entry> out = new ArrayList<Entry>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    Entry e = new Entry();
                    e.source = o.optString("source", "");
                    e.projectId = o.optString("projectId", null);
                    e.fileId = o.optString("fileId", null);
                    e.name = o.optString("name", "");
                    e.path = o.optString("path", "");
                    e.size = o.optLong("size", 0);
                    e.modified = o.optLong("modified", 0);
                    e.kind = o.optString("kind", "other");
                    out.add(e);
                }
                return out;
            } catch (Exception e) {
                return new ArrayList<Entry>();
            }
        }
    }

    private void save(List<Entry> entries) {
        synchronized (lock) {
            try {
                JSONArray arr = new JSONArray();
                for (Entry e : entries) {
                    JSONObject o = new JSONObject();
                    o.put("source", e.source);
                    o.put("projectId", e.projectId);
                    o.put("fileId", e.fileId);
                    o.put("name", e.name);
                    o.put("path", e.path);
                    o.put("size", e.size);
                    o.put("modified", e.modified);
                    o.put("kind", e.kind);
                    arr.put(o);
                }
                JsonStorage.writeJsonArrayAtomic(indexFile, arr);
            } catch (Exception ignored) {}
        }
    }

    public static String kindOf(String name) {
        FileTypeUtils.Kind k = FileTypeUtils.classify(name);
        if (k == FileTypeUtils.Kind.IMAGE) return "image";
        if (k == FileTypeUtils.Kind.VIDEO) return "video";
        if (k == FileTypeUtils.Kind.AUDIO) return "audio";
        if (k == FileTypeUtils.Kind.PDF || k == FileTypeUtils.Kind.DOCUMENT) return "document";
        if (k == FileTypeUtils.Kind.TEXT || k == FileTypeUtils.Kind.MARKDOWN || k == FileTypeUtils.Kind.CSV) return "text";
        return "other";
    }

    public static boolean isContentSearchable(Entry e) {
        if (e == null) return false;
        if (!"text".equals(e.kind)) return false;
        return e.size >= 0 && e.size <= MAX_CONTENT_BYTES;
    }

    public static File resolveFile(Context context, Entry e) {
        try {
            if (e == null) return null;
            if ("public".equals(e.source)) {
                File root = ContentStore.getPublicFilesDir(context);
                File f = new File(root, e.path == null ? e.name : e.path);
                String rp = root.getCanonicalPath();
                String fp = f.getCanonicalPath();
                if (!fp.equals(rp) && !fp.startsWith(rp + File.separator)) return null;
                return f.isFile() ? f : null;
            }
            if ("project".equals(e.source) && e.projectId != null && e.fileId != null) {
                Records.FileRecord r = FileStore.get(context, e.projectId, e.fileId);
                if (r == null) return null;
                return FileStore.contentFile(context, r);
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static String contentSnippet(File file, String qLower) {
        if (file == null || !file.isFile() || qLower == null || qLower.isEmpty()) return null;
        if (file.length() > MAX_CONTENT_BYTES) return null;
        try {
            byte[] buf = new byte[(int) file.length()];
            InputStream in = new BufferedInputStream(new FileInputStream(file));
            try {
                int off = 0;
                while (off < buf.length) {
                    int n = in.read(buf, off, buf.length - off);
                    if (n < 0) break;
                    off += n;
                }
                if (off != buf.length) return null;
            } finally {
                in.close();
            }
            // quick binary guard
            int check = Math.min(buf.length, 512);
            for (int i = 0; i < check; i++) {
                byte b = buf[i];
                if (b == 0) return null;
            }
            String text = new String(buf, "UTF-8");
            String lower = text.toLowerCase(Locale.US);
            int idx = lower.indexOf(qLower);
            if (idx < 0) return null;
            int start = Math.max(0, idx - 40);
            int end = Math.min(text.length(), idx + qLower.length() + 60);
            String s = text.substring(start, end).replace('\n', ' ').replace('\r', ' ').trim();
            if (start > 0) s = "…" + s;
            if (end < text.length()) s = s + "…";
            return s;
        } catch (Exception e) {
            return null;
        }
    }

    private static Entry copy(Entry e) {
        Entry c = new Entry();
        c.source = e.source; c.projectId = e.projectId; c.fileId = e.fileId;
        c.name = e.name; c.path = e.path; c.size = e.size; c.modified = e.modified; c.kind = e.kind;
        return c;
    }
}
