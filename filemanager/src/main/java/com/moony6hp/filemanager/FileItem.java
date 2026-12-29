package com.moony6hp.filemanager;

import java.io.File;

public class FileItem {
    public final File file;
    public boolean selected = false;

    public FileItem(File file) {
        this.file = file;
    }

    public String getName() {
        return file.getName();
    }

    public boolean isDirectory() {
        return file.isDirectory();
    }

    public long getSize() {
        return file.isDirectory() ? 0L : file.length();
    }

    public long getLastModified() {
        return file.lastModified();
    }
}
