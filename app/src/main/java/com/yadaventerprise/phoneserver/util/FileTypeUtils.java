package com.yadaventerprise.phoneserver.util;

import java.util.Locale;

/** Central place that decides which built-in viewer (if any) handles a given file. */
public class FileTypeUtils {

    public enum Kind { IMAGE, VIDEO, AUDIO, TEXT, MARKDOWN, CSV, DOCUMENT, PDF, OTHER }

    public static Kind classify(String filename) {
        String ext = extension(filename);
        switch (ext) {
            case "jpg": case "jpeg": case "png": case "gif": case "webp": case "bmp":
                return Kind.IMAGE;
            case "mp4": case "3gp": case "mkv": case "webm": case "mov": case "m4v":
                return Kind.VIDEO;
            case "mp3": case "wav": case "m4a": case "aac": case "ogg": case "flac":
                return Kind.AUDIO;
            case "md": case "markdown":
                return Kind.MARKDOWN;
            case "csv": case "tsv":
                return Kind.CSV;
            case "docx": case "xlsx": case "pptx":
            case "odt": case "ods": case "odp": case "epub":
                return Kind.DOCUMENT;
            case "txt": case "json": case "log": case "xml":
            case "html": case "htm": case "css": case "js": case "java": case "gradle":
                return Kind.TEXT;
            case "pdf":
                return Kind.PDF;
            default:
                return Kind.OTHER;
        }
    }

    /** True when the built-in text viewer can open the file (read-only or editable). */
    public static boolean isTextEditable(String filename) {
        Kind kind = classify(filename);
        return kind == Kind.TEXT || kind == Kind.MARKDOWN || kind == Kind.CSV;
    }

    public static String extension(String filename) {
        if (filename == null) return "";
        String name = filename.substring(Math.max(filename.lastIndexOf('/'), filename.lastIndexOf('\\')) + 1);
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return "";
        return name.substring(dot + 1).toLowerCase(Locale.US);
    }

    public static String guessMime(String filename) {
        String ext = extension(filename);
        if (ext.isEmpty()) return "*/*";
        String mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        return mime != null ? mime : "*/*";
    }
}
