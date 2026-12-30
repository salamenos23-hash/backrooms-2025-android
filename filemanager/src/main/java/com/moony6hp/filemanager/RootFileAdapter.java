package com.moony6hp.filemanager;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

public class RootFileAdapter extends BaseAdapter {

    public interface Listener {
        void onItemClick(int position);

        void onItemLongClick(int position);
    }

    private final Context ctx;
    private List<RootFileItem> items;
    private boolean selectionMode = false;
    private final Listener listener;

    public RootFileAdapter(Context ctx, List<RootFileItem> items, Listener listener) {
        this.ctx = ctx;
        this.items = items;
        this.listener = listener;
    }

    public void setItems(List<RootFileItem> items) {
        this.items = items;
        notifyDataSetChanged();
    }

    public void setSelectionMode(boolean on) {
        selectionMode = on;
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public RootFileItem getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(final int position, View convertView, ViewGroup parent) {
        View v = convertView;
        if (v == null) {
            v = LayoutInflater.from(ctx).inflate(R.layout.list_item_file, parent, false);
        }
        final RootFileItem item = items.get(position);
        ImageView icon = v.findViewById(R.id.icon);
        TextView name = v.findViewById(R.id.name);
        TextView subtitle = v.findViewById(R.id.subtitle);
        CheckBox check = v.findViewById(R.id.check);
        View badge = v.findViewById(R.id.icon_badge);

        int iconRes;
        int accent;
        if (item.isDirectory) {
            iconRes = R.drawable.ic_folder;
            accent = ctx.getColor(R.color.accent_cyan);
        } else {
            String ext = extOf(item.name);
            if (FileOps.IMAGE_EXTENSIONS.contains(ext)) {
                iconRes = R.drawable.ic_image;
                accent = ctx.getColor(R.color.accent_magenta);
            } else if (FileOps.VIDEO_EXTENSIONS.contains(ext)) {
                iconRes = R.drawable.ic_video;
                accent = ctx.getColor(R.color.primary_purple);
            } else if (FileOps.AUDIO_EXTENSIONS.contains(ext)) {
                iconRes = R.drawable.ic_audio;
                accent = ctx.getColor(R.color.accent_teal);
            } else if ("apk".equals(ext)) {
                iconRes = R.drawable.ic_apk;
                accent = ctx.getColor(R.color.accent_amber);
            } else if (ext.equals("zip") || ext.equals("rar") || ext.equals("7z") || ext.equals("tar") || ext.equals("gz")) {
                iconRes = R.drawable.ic_zip;
                accent = ctx.getColor(R.color.accent_lavender);
            } else if (ext.equals("txt") || ext.equals("pdf") || ext.equals("doc") || ext.equals("docx") || ext.equals("xls") || ext.equals("xlsx")) {
                iconRes = R.drawable.ic_doc;
                accent = ctx.getColor(R.color.text_secondary);
            } else {
                iconRes = R.drawable.ic_file_generic;
                accent = ctx.getColor(R.color.text_secondary);
            }
        }
        icon.setImageResource(iconRes);
        icon.setColorFilter(accent);
        if (badge != null) badge.setBackgroundTintList(ColorStateList.valueOf(accent));
        name.setText(item.name);
        if (item.isDirectory) {
            subtitle.setText(R.string.folder_label);
        } else {
            String date = DateFormat.format("MMM d, yyyy", item.modifiedEpochSeconds * 1000L).toString();
            subtitle.setText(FileOps.humanSize(item.size) + " \u2022 " + date);
        }
        if (check != null) {
            check.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
            check.setChecked(item.selected);
        }
        v.setBackgroundResource(item.selected ? R.drawable.bg_item_selected : R.drawable.bg_item_normal);

        v.setOnClickListener(view -> listener.onItemClick(position));
        v.setOnLongClickListener(view -> {
            listener.onItemLongClick(position);
            return true;
        });
        return v;
    }

    private String extOf(String name) {
        int dot = name.lastIndexOf('.');
        return (dot > 0 && dot < name.length() - 1) ? name.substring(dot + 1).toLowerCase(Locale.US) : "";
    }
}
