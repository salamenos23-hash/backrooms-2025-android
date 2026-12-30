package com.moony6hp.filemanager;

public class RootFileItem {
    public final String name;
    public final String path;
    public final boolean isDirectory;
    public final long size;
    public final long modifiedEpochSeconds;
    public boolean selected = false;

    public RootFileItem(String name, String path, boolean isDirectory, long size, long modifiedEpochSeconds) {
        this.name = name;
        this.path = path;
        this.isDirectory = isDirectory;
        this.size = size;
        this.modifiedEpochSeconds = modifiedEpochSeconds;
    }
}
