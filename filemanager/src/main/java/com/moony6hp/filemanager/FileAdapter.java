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

public class FileAdapter extends BaseAdapter {

    public interface Listener {
        void onItemClick(int position);
        void onItemLongClick(int position);
    }

    private final Context ctx;
    private List<FileItem> items;
    private boolean gridMode = false;
    private boolean selectionMode = false;
    private final Listener listener;

    public FileAdapter(Context ctx, List<FileItem> items, Listener listener) {
        this.ctx = ctx;
        this.items = items;
        this.listener = listener;
    }

    public void setItems(List<FileItem> items) {
        this.items = items;
        notifyDataSetChanged();
    }

    public void setGridMode(boolean grid) {
        this.gridMode = grid;
        notifyDataSetChanged();
    }

    public void setSelectionMode(boolean on) {
        this.selectionMode = on;
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public FileItem getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(final int position, View convertView, ViewGroup parent) {
        int layout = gridMode ? R.layout.grid_item_file : R.layout.list_item_file;
        View v = convertView;
        Object tag = v != null ? v.getTag(R.id.tag_layout_kind) : null;
        if (v == null || !(tag instanceof Boolean) || ((Boolean) tag) != gridMode) {
            v = LayoutInflater.from(ctx).inflate(layout, parent, false);
            v.setTag(R.id.tag_layout_kind, gridMode);
        }

        final FileItem item = items.get(position);
        ImageView icon = v.findViewById(R.id.icon);
        TextView name = v.findViewById(R.id.name);
        TextView subtitle = v.findViewById(R.id.subtitle);
        CheckBox check = v.findViewById(R.id.check);

        icon.setImageResource(FileOps.iconFor(item));
        int accent = ctx.getColor(FileOps.accentColorRes(item));
        icon.setColorFilter(accent);
        View badge = v.findViewById(R.id.icon_badge);
        if (badge != null) badge.setBackgroundTintList(ColorStateList.valueOf(accent));
        name.setText(item.getName());

        if (subtitle != null) {
            if (item.isDirectory()) {
                String[] children = item.file.list();
                int count = children != null ? children.length : 0;
                subtitle.setText(count + " item" + (count == 1 ? "" : "s"));
            } else {
                String date = DateFormat.format("MMM d, yyyy", item.getLastModified()).toString();
                subtitle.setText(FileOps.humanSize(item.getSize()) + " \u2022 " + date);
            }
        }

        if (check != null) {
            check.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
            check.setChecked(item.selected);
        }

        v.setBackgroundResource(item.selected ? R.drawable.bg_item_selected : R.drawable.bg_item_normal);

        v.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                listener.onItemClick(position);
            }
        });
        v.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View view) {
                listener.onItemLongClick(position);
                return true;
            }
        });
        return v;
    }
}
