# Manual on-device verification checklist — Advanced File Management 2.0

Use this on a real Android device with the debug APK. Mark each item PASS / FAIL / N/A and keep the notes: they are the evidence that a step works on hardware.

## 0. Preparation

- [ ] Install `/sdcard/Download/phoneserver-admin-debug.apk` (SHA-256 `a59ab67ec2f5d68c5a5afbdc3f77422f6b233d181370f9870f46247c55011bbe`). Allow installation from Files/Downloads if prompted.
- [ ] Open PhoneServer and grant any runtime permissions it asks for (notifications/foreground service; all-files access only if you use shared-storage browsing).
- [ ] Home screen → **Start** / **Start Server**. Wait until the server shows as running.
- [ ] Write down the device URL shown by the app: `http://<device-ip>:8080/`. Do not change the port or add `/admin`.
- [ ] From a PC on the same Wi-Fi, verify `curl http://<device-ip>:8080/status` returns JSON.
- [ ] Security Center → **WebDAV** → enable **Allow remote file access**. Confirm the file-API password or bearer token you will use.
- [ ] Public Files → **+ / Add** → **New Folder** → create `QA`, then `QA/Step1`, `QA/Step2`, `QA/Step3`, `QA/Step4`, `QA/Step5`, `QA/SyncLocal`. Keep all test data under `QA/`.
- [ ] Prepare a few small test files: `v1.txt`, `v2.txt`, `dup-a.txt`, `dup-b.txt` (identical bytes), a small image, video, audio, PDF, and if available `.md`, `.csv`, `.docx`, `.xlsx`, `.pptx`, `.odt`, `.epub`.
- [ ] IMPORTANT: do not point sync at `/storage/emulated/0/AndroidIDEProjects/phoneserver`; do not empty the recycle bin until the end; do not delete any pre-existing user files.

Authentication shortcut used below:

- If using the file password: `curl -u :<password> ...`
- If using a bearer token: `curl -H "Authorization: Bearer <token>" ...`
- In the app’s sync editor, put the password/token in its own field, never in the URL.

---

## Step 1 — Recycle bin, previews, duplicates

### 1A Public file delete / restore

- [ ] In `QA/Step1`, create `delete-me.txt` with text `one`.
- [ ] Tap the file → **Delete**. Expected: it disappears from `QA/Step1`.
- [ ] Files → **Bin**. Expected: `delete-me.txt` is listed with its original location and a timestamp.
- [ ] Bin → **Restore**. Expected: file returns to `QA/Step1`; bin entry is gone; content is still `one`.

### 1B Restore conflict handling

- [ ] Delete `delete-me.txt` again.
- [ ] Recreate `QA/Step1/delete-me.txt` with different text `two`.
- [ ] Bin → **Restore** the deleted entry. Expected: a **Restore conflict** dialog appears with **Keep both** and **Replace (keep existing in bin)**.
- [ ] Choose **Keep both**. Expected: the new `two` file remains at the original name; the restored `one` file gets a non-conflicting name; nothing is silently overwritten.
- [ ] Delete the restored copy again, recreate a different original file, then test **Replace**. Expected: the existing file is moved into the bin before the restored file takes the original name.

### 1C Project file and folder recycle

- [ ] Projects → create `QA Project` (or use a disposable project).
- [ ] Upload `p1.txt`; create folder `a/b` and upload `p2.txt` into it.
- [ ] Delete `p1.txt` → Bin → Restore. Expected: file returns to the same project folder.
- [ ] Delete folder `a` → Bin. Expected: every file under `a/b` appears in the bin, not just a folder shell.
- [ ] Restore the folder entries. Expected: `a/b/p2.txt` exists again with original content.
- [ ] Optional API check: `POST /api/delete` with `permanent=1` permanently deletes; without it the item goes to the bin.

### 1D Empty bin / permanent delete

- [ ] Bin → select one test item → **Delete permanently** → confirm. Expected: item is gone and cannot be restored.
- [ ] Bin → **Empty bin** → confirm. Expected: all remaining test entries are removed. Do this only when you are finished with Step 1 test data.

### 1E Preview routing

For each file below, tap it in Files or Project Files and verify the viewer:

- [ ] Image → image viewer, zoom/pan works.
- [ ] Video → video player, play/seek works.
- [ ] Audio → music player, play/pause works.
- [ ] Plain text → text viewer; **Edit as text** shows Save.
- [ ] PDF → PDF viewer.
- [ ] `.md` → rendered Markdown (headings/lists/code/links), not raw source.
- [ ] `.csv` / `.tsv` → aligned monospaced table, quoted fields handled.
- [ ] `.docx`, `.xlsx`, `.pptx`, `.odt/.ods/.odp`, `.epub` → extracted text in the document viewer.
- [ ] A deliberately corrupted `.docx` → safe error plus **Open with** chooser; app does not crash.

### 1F Duplicate finder

- [ ] Put `dup-a.txt` and `dup-b.txt` with identical bytes in `QA/Step1` (and optionally one identical copy in a project).
- [ ] Files → **Dupes** → **Scan**. Expected: a group with 2+ copies, hash prefix, per-copy size/location, and “reclaimable (not deleted)”.
- [ ] Tap a copy → containing folder opens pre-filtered.
- [ ] Copy menu → **Move this copy to recycle bin** → confirm. Expected: only that copy disappears; the other copies remain; bin contains the moved copy.
- [ ] Rescan. Expected: group count updates; no bulk-delete action exists.

**Step 1 result:** PASS / FAIL — Notes:

---

## Step 2 — File versioning

### 2A Public file versions

- [ ] In `QA/Step2`, add `version.txt` containing `V1 alpha` using **Add → Add File**.
- [ ] Overwrite it with a same-named file containing `V2 beta` using **Add → Add File**. (Text edit/save does not create a version; use Add File for this check.)
- [ ] Tap `version.txt` → **Version history**. Expected: at least one version with reason `before-upload-overwrite`.
- [ ] Version → **Preview**. Expected: old content is readable.
- [ ] Version → **Compare**. Expected: line diff highlights `V1 alpha` → `V2 beta`.
- [ ] Version → **Restore** → confirm. Expected: current file becomes `V1 alpha`; a new `before-restore` version was saved first.
- [ ] Version → **Delete** → confirm. Expected: that version is removed; current file unchanged.
- [ ] Repeat overwrite 21+ times on a throwaway file. Expected: only the newest 20 versions are kept.

### 2B Project file versions

- [ ] In `QA Project`, upload `pv.txt` with `P1`, then upload same filename with `P2`.
- [ ] File menu → **Version history**. Expected: previous version present.
- [ ] Test **Preview / open**, **View as text**, **Compare**, **Restore**, and **Delete** as above.
- [ ] Restore, then overwrite again. Expected: `before-restore` and overwrite versions both appear in order.

### 2C Version API (optional but recommended)

```bash
BASE=http://<device-ip>:8080
curl -u :<password> "$BASE/api/versions?path=QA/Step2/version.txt"
curl -u :<password> "$BASE/api/versions/download?versionId=<id>"
curl -u :<password> -H 'Content-Type: application/json' \
  -d '{"versionId":"<id>"}' "$BASE/api/versions/restore"
curl -u :<password> -X DELETE "$BASE/api/versions/delete?versionId=<id>"
```

- [ ] `/docs/a.txt`, `docs/a.txt`, and `docs\a.txt` address the same normalized history key when tested with your own throwaway file.

**Step 2 result:** PASS / FAIL — Notes:

---

## Step 3 — Background transfers and resumable uploads

### 3A New download with pause/resume/cancel/retry

- [ ] Files → **Transfers** → **New download**.
- [ ] Enter a reachable URL that supports HTTP Range. A convenient choice is a large test file on this server, e.g. `http://<device-ip>:8080/files/QA/Step3/large.bin?pw=<password>`.
- [ ] Tap **Download**. Expected: row appears with queued/running status and increasing progress.
- [ ] While running, tap **Pause**. Expected: transfer stops after the current chunk and shows paused.
- [ ] Tap the same control again (**Resume**). Expected: progress continues from the saved offset; no restart from 0.
- [ ] Start another download and tap **Cancel** → confirm. Expected: transfer stops; partial download data is removed.
- [ ] Start a failing/invalid URL transfer. Expected: error is shown and **Retry** is available.
- [ ] Verify the completed file appears in the PhoneServer downloads folder with the expected size/checksum.

### 3B Project upload as background resumable transfer

- [ ] Project Files → **Upload** a moderately large file. Expected toast: “Upload queued (resumable). Open Transfers for progress.”
- [ ] Open **Transfers** from Project Files action row. Expected: upload row with progress/status.
- [ ] If possible, interrupt the network mid-upload, then restore it. Expected: upload resumes from the reported offset and completes; SHA-256 verifies before commit.
- [ ] Verify the project file exists and opens correctly after completion.

### 3C WebDAV resumable PUT (optional)

```bash
DAV=http://<device-ip>:8080/dav/QA/Step3
printf 'hello' > part1.bin
printf 'world' > part2.bin
curl -u :<password> -X MKCOL "$DAV/"
curl -u :<password> -X PUT -H 'Content-Range: bytes 0-4/10' --data-binary @part1.bin "$DAV/chunked.bin"
curl -u :<password> -X PUT -H 'Content-Range: bytes 5-9/10' --data-binary @part2.bin "$DAV/chunked.bin"
```

- [ ] First chunk returns `nextOffset: 5`; second returns completion; final file content is `helloworld`; wrong offset returns `409 offset mismatch`.

**Step 3 result:** PASS / FAIL — Notes:

---

## Step 4 — Storage analyzer and search

- [ ] Files → **Analyze**. Expected: summary shows public file count, total size, by-type breakdown, and largest files.
- [ ] Tap a largest-file row. Expected: containing folder opens.
- [ ] Project Files → **Analyze**. Expected: project name, file count/size/quota, by-type breakdown, and largest project files.
- [ ] Project Details → **Storage analyzer**. Expected: same project view opens.
- [ ] In analyzer, type a known filename in **Search** → **Search**. Expected: matching name/path rows with snippets.
- [ ] Tap **Rebuild index**. Expected: search still returns the same file after reindexing.
- [ ] Tap **Content: off** → **Content: on**. Expected: label changes and a phrase inside a small text file is found with a snippet.
- [ ] Try a binary or >256 KB file as content search target. Expected: it is not read/binary-guarded; no crash.
- [ ] If **Issues** are reported in project mode, tap **Cleanup**. Expected: explicit confirmation before anything is removed; nothing is cleaned automatically.

**Step 4 result:** PASS / FAIL — Notes:

---

## Step 5 — External SD / USB OTG

Requires a real removable SD card or USB OTG drive. If unavailable, mark N/A and do not claim this step verified.

- [ ] Files → **SD / USB**. Expected: mounted removable volume appears with state and “No access yet”.
- [ ] **Grant access** → select the drive root in the system tree picker. Expected: “Access granted” and the saved tree appears.
- [ ] **Open**. Expected: browser lists folders first, hides hidden files according to Files setting, **Up** navigates correctly, path label matches the tree.
- [ ] Set **Import destination** to `QA/Step5`. Expected: label shows `/files/QA/Step5`.
- [ ] Tap a small file → **Import** → confirm. Expected: file appears in public Files under `QA/Step5`; toast reports counts; no upload to a project.
- [ ] Use **Import folder** on a folder with subfolders. Expected: nested files copied; skipped items are listed individually if any; 5,000-file / 512 MB / 16-level caps are respected.
- [ ] Import the same filename again over an existing target. Expected: previous target is snapshot into **Version history** before replacement; content matches the newer source.
- [ ] **Check stream** after importing a small media file. Expected: `206 Partial Content`, `Accept-Ranges: bytes`, zero-based `Content-Range`. If HTTPS-only is configured, use a player/browser instead of the HTTP probe.
- [ ] Optional PC probe:

```bash
curl -i -u :<password> -H 'Range: bytes=0-1023' \
  "http://<device-ip>:8080/files/QA/Step5/<sample.mp4>"
```

- [ ] **Forget** the grant. Expected: saved access is removed; **Grant again** is available if the tree is still inserted.
- [ ] Revoke permission in Android settings, return to the screen. Expected: entry shows “Access revoked by Android”; **Grant again** works.

**Step 5 result:** PASS / FAIL / N/A — Notes:

---

## Step 6 — Smart sync (WebDAV)

The app can sync to its own WebDAV endpoint. Use a separate remote folder so it never syncs into itself.

### 6A Setup and validation

- [ ] Security Center → **WebDAV** → **Allow remote file access** is ON; password/token ready.
- [ ] Transfers → **Sync** → **Add**.
- [ ] Try `ftp://host/dav`, `https://user:pass@host/dav`, and `http:///dav`. Expected errors: http(s) only, no embedded credentials, host required.
- [ ] Save a valid config:
  - Name: `QA sync`
  - URL: `http://127.0.0.1:8080/dav/QA/SyncRemote` (use the device IP if syncing from another device)
  - Local public folder: `QA/SyncLocal`
  - Mode: **Upload**
  - Conflict: **Keep both (safe)**
  - Password or bearer token in its own field; leave username blank for password auth.
- [ ] Reopen/edit the config. Expected: all fields persist; URL has no trailing slash or credentials.

### 6B Upload idempotency

- [ ] Add `QA/SyncLocal/a.txt` with `local v1`.
- [ ] Config → **Sync now** → Logs. Expected: status completed, `filesCopied=1`, log action `upload`; remote has `a.txt` (verify with WebDAV client or `curl -X PROPFIND`).
- [ ] **Sync now** again. Expected: `filesCopied=0`, log `skip / Already in sync`; no duplicate upload.

```bash
DAV=http://<device-ip>:8080/dav/QA/SyncRemote
curl -i -u :<password> -X PROPFIND -H 'Depth: 1' "$DAV/"
```

### 6C Two-way copies new files in both directions

- [ ] Edit config mode → **Two-way**.
- [ ] Add `QA/SyncLocal/b.txt` with `local b`. Sync. Expected: `b.txt` uploaded.
- [ ] From PC, PUT `remote c` to `$DAV/c.txt`. Sync. Expected: `c.txt` downloaded into `QA/SyncLocal`.

```bash
printf 'remote c' > c.txt
curl -i -u :<password> -T c.txt "$DAV/c.txt"
```

### 6D Conflicts

- [ ] Baseline `a.txt` as `local v1` both sides.
- [ ] Change local `a.txt` to `local v2`; PUT remote `a.txt` to `remote v3` from PC.
- [ ] Sync with **Keep both**. Expected: `conflicts=1`; local `local v2` remains; a timestamped `(conflict-...)` copy containing `remote v3` appears; no silent overwrite.
- [ ] Sync again. Expected: no new conflict copy; run shows skip/already-in-sync.
- [ ] Change config to **Prefer local**, alter only the remote copy, sync. Expected: local file unchanged; log records the conflict; state baseline updated.
- [ ] Change config to **Prefer remote**, alter only the local copy, sync. Expected: local file is overwritten by remote; public **Version history** for `a.txt` has a `before-sync-download` snapshot.

### 6E Deletions are not silently resurrected

- [ ] After a clean sync, delete remote `a.txt` (WebDAV DELETE or `rm` in the public `QA/SyncRemote` folder). Run upload/two-way sync. Expected: local `a.txt` kept; log says “Remote copy is missing; local copy kept”.
- [ ] Recreate and sync a clean remote/local pair, then delete local `b.txt`. Run download/two-way sync. Expected: remote `b.txt` kept; log says “Local copy is missing; remote copy kept”.

### 6F File/folder name conflicts

- [ ] Create a local folder `QA/SyncLocal/clash` and a remote file `clash` (or the reverse).
- [ ] Sync with **Keep both** / **Prefer remote**. Expected: conflict logged; local file renamed to a conflict name before the folder is materialized; no file is destroyed.
- [ ] Repeat with **Prefer local**. Expected: local copy kept and uploaded under a conflict name; remote folder is not clobbered.

### 6G Pause / resume / cancel

- [ ] Create 20–30 small files or one large file in `QA/SyncLocal`.
- [ ] Start sync, quickly tap **Pause**. Expected: run status becomes `paused`; it stops after the current file operation.
- [ ] Tap **Resume**. Expected: a new run starts; previously copied files are skipped (no duplicates); run completes.
- [ ] Start another sync and tap **Cancel** → confirm. Expected: status `canceled`; stops after current operation; a later sync is still idempotent.

### 6H Bounds and invalid inputs

- [ ] URL with `file://`, embedded credentials, no host, or fragment → rejected when saving.
- [ ] Local path `../escape` or absolute `/sdcard/...` → rejected as invalid.
- [ ] Remote name containing `/` or `..` is skipped with a warning in the log.
- [ ] Optional: an oversized (>512 MB) file is logged as an error and skipped; run finishes with failed status.
- [ ] Optional: nested folders past 16 levels are skipped with a depth-limit warning.

### 6I Delete config cleanup

- [ ] Config → **Delete** → confirm. Expected message says public/remote files are untouched.
- [ ] Config disappears; Logs/runs and baseline for that config are gone.
- [ ] Re-create the same config and sync. Expected: files upload/download again (no stale baseline), while the public and remote test files from earlier remain.

**Step 6 result:** PASS / FAIL — Notes:

---

## Final checks

- [ ] Public URL is still `http://<device-ip>:8080/`; no `/admin` route was added or used.
- [ ] No file under `/storage/emulated/0/AndroidIDEProjects/phoneserver` was modified by this verification.
- [ ] Recycle bin emptied only of `QA` test data.
- [ ] Server still starts after app restart.
- [ ] Record device model, Android version, APK SHA-256, and any screenshots/logs for failures.

**Overall:** PASS / FAIL — Owner: __________ — Date: __________
