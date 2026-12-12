package com.yadaventerprise.phoneserver.data.files;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.Records;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.storage.FileStore;
import com.yadaventerprise.phoneserver.data.storage.ProjectStore;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class DuplicateFinder {
    public static class Entry {
        public String source; // project|public
        public String projectId;
        public String fileId;
        public String name;
        public String path;
        public long size;
        public String hash;
    }
    public static class Group {
        public String hash;
        public long size;
        public final List<Entry> entries = new ArrayList<Entry>();
    }
    public static class Result {
        public final List<Group> groups = new ArrayList<Group>();
        public int filesScanned;
        public long reclaimableBytes;
    }

    public static Result scan(Context context) {
        Result result = new Result();
        Map<String, List<Entry>> byHash = new HashMap<String, List<Entry>>();

        // Project files (DB-backed, checksum already stored when available)
        try {
            List<Records.ProjectRecord> projects = ProjectStore.list(context);
            for (Records.ProjectRecord p : projects) {
                List<Records.FileRecord> files = FileStore.listAll(context, p.id);
                for (Records.FileRecord f : files) {
                    Entry e = new Entry();
                    e.source = "project"; e.projectId = p.id; e.fileId = f.id;
                    e.name = f.originalName; e.path = (f.folderPath == null || f.folderPath.isEmpty()) ? f.originalName : (f.folderPath + "/" + f.originalName);
                    e.size = f.sizeBytes; e.hash = f.checksum;
                    if (e.hash == null || e.hash.isEmpty()) {
                        try { e.hash = sha256(FileStore.contentFile(context, f)); } catch (Exception ignored) { e.hash = ""; }
                    }
                    if (e.hash == null || e.hash.isEmpty()) continue;
                    result.filesScanned++;
                    put(byHash, e.hash, e);
                }
            }
        } catch (Exception ignored) {}

        // Public files
        try {
            File root = ContentStore.getPublicFilesDir(context);
            scanPublic(root, root, byHash, result);
        } catch (Exception ignored) {}

        for (Map.Entry<String, List<Entry>> me : byHash.entrySet()) {
            List<Entry> entries = me.getValue();
            if (entries.size() > 1) {
                Group g = new Group();
                g.hash = me.getKey();
                g.size = entries.get(0).size;
                g.entries.addAll(entries);
                // reclaimable: keep one
                for (int i = 1; i < entries.size(); i++) result.reclaimableBytes += entries.get(i).size;
                result.groups.add(g);
            }
        }
        Collections.sort(result.groups, new Comparator<Group>() {
            @Override public int compare(Group a, Group b) {
                long sa = a.size * Math.max(0, a.entries.size() - 1);
                long sb = b.size * Math.max(0, b.entries.size() - 1);
                return Long.compare(sb, sa);
            }
        });
        return result;
    }

    private static void scanPublic(File root, File dir, Map<String, List<Entry>> byHash, Result result) {
        File[] children = dir == null ? null : dir.listFiles();
        if (children == null) return;
        for (File f : children) {
            if (f.isDirectory()) { scanPublic(root, f, byHash, result); continue; }
            if (!f.isFile()) continue;
            Entry e = new Entry();
            e.source = "public"; e.name = f.getName();
            e.path = relative(root, f); e.size = f.length();
            e.hash = sha256(f);
            if (e.hash == null || e.hash.isEmpty()) continue;
            result.filesScanned++;
            put(byHash, e.hash, e);
        }
    }

    private static void put(Map<String, List<Entry>> map, String hash, Entry e) {
        List<Entry> list = map.get(hash);
        if (list == null) { list = new ArrayList<Entry>(); map.put(hash, list); }
        list.add(e);
    }

    private static String relative(File root, File file) {
        try {
            String rp = root.getCanonicalPath();
            String p = file.getCanonicalPath();
            if (p.startsWith(rp)) {
                String rel = p.substring(rp.length());
                if (rel.startsWith(File.separator)) rel = rel.substring(1);
                return rel.replace(File.separatorChar, '/');
            }
        } catch (Exception ignored) {}
        return file.getName();
    }

    public static String sha256(File file) {
        try (InputStream in = new FileInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192]; int r;
            while ((r = in.read(buf)) != -1) md.update(buf, 0, r);
            byte[] digest = md.digest();
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) { sb.append(Character.forDigit((b >> 4) & 0xF, 16)); sb.append(Character.forDigit(b & 0xF, 16)); }
            return sb.toString();
        } catch (Exception e) { return ""; }
    }
}
