package com.moony6hp.filemanager;

import android.content.Context;
import android.net.Uri;
import android.webkit.MimeTypeMap;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.DecimalFormat;
import java.util.Locale;

public final class FileOps {
    private FileOps() {}

    public static final java.util.Set<String> IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic");
    public static final java.util.Set<String> VIDEO_EXTENSIONS = setOf("mp4", "mkv", "avi", "mov", "webm", "3gp");
    public static final java.util.Set<String> AUDIO_EXTENSIONS = setOf("mp3", "wav", "flac", "ogg", "m4a", "aac");

    private static java.util.Set<String> setOf(String... items) {
        java.util.Set<String> s = new java.util.HashSet<>();
        java.util.Collections.addAll(s, items);
        return s;
    }

    public static boolean isImage(File f) {
        return !f.isDirectory() && IMAGE_EXTENSIONS.contains(extension(f.getName()).toLowerCase(Locale.US));
    }

    public static boolean isVideo(File f) {
        return !f.isDirectory() && VIDEO_EXTENSIONS.contains(extension(f.getName()).toLowerCase(Locale.US));
    }

    public static boolean isAudio(File f) {
        return !f.isDirectory() && AUDIO_EXTENSIONS.contains(extension(f.getName()).toLowerCase(Locale.US));
    }

    public static String humanSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        int exp = (int) (Math.log(bytes) / Math.log(1024));
        exp = Math.min(exp, 6);
        String unit = "KMGTPE".charAt(exp - 1) + "B";
        return new DecimalFormat("#,##0.##").format(bytes / Math.pow(1024, exp)) + " " + unit;
    }

    public static boolean deleteRecursive(File f) {
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        return f.delete();
    }

    public static long sizeRecursive(File f) {
        if (!f.isDirectory()) return f.length();
        long total = 0;
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) total += sizeRecursive(c);
        }
        return total;
    }

    public static boolean copyRecursive(File src, File dstDir) {
        try {
            if (src.isDirectory()) {
                File dst = new File(dstDir, src.getName());
                if (!dst.exists() && !dst.mkdirs()) return false;
                File[] children = src.listFiles();
                if (children != null) {
                    for (File c : children) {
                        if (!copyRecursive(c, dst)) return false;
                    }
                }
                return true;
            } else {
                File dst = uniqueTarget(new File(dstDir, src.getName()));
                try (InputStream in = new FileInputStream(src);
                     OutputStream out = new FileOutputStream(dst)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                return true;
            }
        } catch (IOException e) {
            return false;
        }
    }

    private static File uniqueTarget(File dst) {
        if (!dst.exists()) return dst;
        String name = dst.getName();
        String base = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        int i = 1;
        File candidate;
        do {
            candidate = new File(dst.getParentFile(), base + " (" + i + ")" + ext);
            i++;
        } while (candidate.exists());
        return candidate;
    }

    public static boolean moveRecursive(File src, File dstDir) {
        File dst = uniqueTarget(new File(dstDir, src.getName()));
        if (src.renameTo(dst)) return true;
        if (copyRecursive(src, dstDir)) {
            return deleteRecursive(src);
        }
        return false;
    }

    public static String mimeType(File f) {
        String ext = extension(f.getName());
        if (ext.isEmpty()) return "*/*";
        String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.toLowerCase(Locale.US));
        return mime != null ? mime : "*/*";
    }

    public static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return (dot > 0 && dot < name.length() - 1) ? name.substring(dot + 1) : "";
    }

    public static Uri uriFor(Context ctx, File f) {
        return FileProvider.getUriForFile(ctx, ctx.getPackageName() + ".fileprovider", f);
    }

    public static int accentColorRes(FileItem item) {
        if (item.isDirectory()) return R.color.accent_cyan;
        String ext = extension(item.getName()).toLowerCase(Locale.US);
        switch (ext) {
            case "jpg": case "jpeg": case "png": case "gif": case "webp": case "bmp": case "heic":
                return R.color.accent_magenta;
            case "mp4": case "mkv": case "avi": case "mov": case "webm": case "3gp":
                return R.color.primary_purple;
            case "mp3": case "wav": case "flac": case "ogg": case "m4a": case "aac":
                return R.color.accent_teal;
            case "apk":
                return R.color.accent_amber;
            case "zip": case "rar": case "7z": case "tar": case "gz":
                return R.color.accent_lavender;
            default:
                return R.color.text_secondary;
        }
    }

    public static int iconFor(FileItem item) {
        if (item.isDirectory()) return R.drawable.ic_folder;
        String ext = extension(item.getName()).toLowerCase(Locale.US);
        switch (ext) {
            case "jpg": case "jpeg": case "png": case "gif": case "webp": case "bmp": case "heic":
                return R.drawable.ic_image;
            case "mp4": case "mkv": case "avi": case "mov": case "webm": case "3gp":
                return R.drawable.ic_video;
            case "mp3": case "wav": case "flac": case "ogg": case "m4a": case "aac":
                return R.drawable.ic_audio;
            case "apk":
                return R.drawable.ic_apk;
            case "zip": case "rar": case "7z": case "tar": case "gz":
                return R.drawable.ic_zip;
            case "txt": case "pdf": case "doc": case "docx": case "xls": case "xlsx": case "ppt": case "pptx":
                return R.drawable.ic_doc;
            default:
                return R.drawable.ic_file_generic;
        }
    }
}
