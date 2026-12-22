package com.yadaventerprise.phoneserver.data.modules.media;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Ordered playlist of indexed media file ids. */
public final class MediaPlaylist {

    public String id = "";
    public String name = "";
    public final List<String> fileIds = new ArrayList<>();
    public long createdAt;
    public long updatedAt;

    public static MediaPlaylist create(String id, long now, String name) {
        MediaPlaylist list = new MediaPlaylist();
        list.id = MediaServerPolicy.sanitizeId(id);
        list.name = MediaServerPolicy.normalizePlaylistName(name);
        list.createdAt = now;
        list.updatedAt = now;
        return list;
    }

    public boolean add(String fileId) {
        if (!MediaServerPolicy.isValidFileIdForPlaylist(fileId)) return false;
        if (fileIds.contains(fileId)) return false;
        if (fileIds.size() >= MediaServerPolicy.MAX_PLAYLIST_ITEMS) return false;
        fileIds.add(fileId);
        return true;
    }

    public boolean remove(String fileId) {
        return fileId != null && fileIds.remove(fileId);
    }

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("id", id);
            json.put("name", name);
            JSONArray arr = new JSONArray();
            for (String fileId : fileIds) arr.put(fileId);
            json.put("fileIds", arr);
            json.put("itemCount", fileIds.size());
            json.put("createdAt", createdAt);
            json.put("updatedAt", updatedAt);
        } catch (Exception ignored) {
        }
        return json;
    }

    public static MediaPlaylist fromJson(JSONObject json) {
        if (json == null) return null;
        MediaPlaylist list = new MediaPlaylist();
        list.id = MediaServerPolicy.sanitizeId(json.optString("id"));
        list.name = MediaServerPolicy.normalizePlaylistName(json.optString("name"));
        list.createdAt = json.optLong("createdAt");
        list.updatedAt = json.optLong("updatedAt");
        JSONArray arr = json.optJSONArray("fileIds");
        Set<String> seen = new LinkedHashSet<>();
        if (arr != null) {
            int max = Math.min(arr.length(), MediaServerPolicy.MAX_PLAYLIST_ITEMS);
            for (int i = 0; i < max; i++) {
                String fileId = MediaServerPolicy.sanitizeId(arr.optString(i));
                if (!fileId.isEmpty() && seen.add(fileId)) list.fileIds.add(fileId);
            }
        }
        return list.id.isEmpty() ? null : list;
    }

    public static MediaPlaylist copy(MediaPlaylist other) {
        return fromJson(other == null ? null : other.toJson());
    }
}
