package com.moony6hp.filemanager;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.SearchView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.Toolbar;

import java.io.File;
import java.text.DateFormat;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;

public class MainActivity extends Activity implements FileAdapter.Listener {

    private static final int REQ_PERMISSIONS = 100;
    private static final int REQ_MANAGE_STORAGE = 101;

    private static final int SORT_NAME = 0;
    private static final int SORT_SIZE = 1;
    private static final int SORT_DATE = 2;

    private Toolbar toolbar;
    private TextView storageLabel;
    private ProgressBar storageBar;
    private LinearLayout categoryRow;
    private TextView breadcrumb;
    private ListView listView;
    private GridView gridView;
    private View emptyView;
    private ImageButton fab;
    private LinearLayout selectionBar;

    private FileAdapter adapter;
    private java.util.ArrayList<FileItem> currentItems = new java.util.ArrayList<>();
    private File rootDir;
    private File currentDir;
    private String currentCategory = null;
    private String pendingSearchQuery = null;

    private boolean gridMode = false;
    private boolean selectionMode = false;
    private int sortField = SORT_NAME;
    private boolean sortAscending = true;

    private java.util.ArrayList<File> clipboard = new java.util.ArrayList<>();
    private boolean clipboardCut = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        toolbar = findViewById(R.id.toolbar);
        storageLabel = findViewById(R.id.storage_label);
        storageBar = findViewById(R.id.storage_bar);
        categoryRow = findViewById(R.id.category_row);
        breadcrumb = findViewById(R.id.breadcrumb);
        listView = findViewById(R.id.list_view);
        gridView = findViewById(R.id.grid_view);
        emptyView = findViewById(R.id.empty_view);
        fab = findViewById(R.id.fab);
        selectionBar = findViewById(R.id.selection_bar);

        adapter = new FileAdapter(this, currentItems, this);
        listView.setAdapter(adapter);
        gridView.setAdapter(adapter);

        toolbar.setTitle(R.string.app_name);
        toolbar.setLogo(R.drawable.ic_launcher_foreground);
        toolbar.inflateMenu(R.menu.menu_main);
        toolbar.setOnMenuItemClickListener(new Toolbar.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                return handleToolbarItem(item);
            }
        });
        wireSearchView();
        updateNavIcon();

        fab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showFabMenu();
            }
        });

        findViewById(R.id.action_copy).setOnClickListener(v -> startCopy());
        findViewById(R.id.action_move).setOnClickListener(v -> startMove());
        findViewById(R.id.action_rename).setOnClickListener(v -> startRename());
        findViewById(R.id.action_share).setOnClickListener(v -> startShare());
        findViewById(R.id.action_delete).setOnClickListener(v -> startDelete());
        findViewById(R.id.action_info).setOnClickListener(v -> showInfo());

        buildCategoryChips();
        rootDir = Environment.getExternalStorageDirectory();
        ensurePermissions();
    }

    // ---------- permissions ----------

    private void ensurePermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (Environment.isExternalStorageManager()) {
                loadDirectory(rootDir);
            } else {
                try {
                    Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                    intent.setData(Uri.parse("package:" + getPackageName()));
                    startActivityForResult(intent, REQ_MANAGE_STORAGE);
                } catch (ActivityNotFoundException e) {
                    Intent intent = new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
                    startActivityForResult(intent, REQ_MANAGE_STORAGE);
                }
            }
        } else {
            boolean read = checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
            boolean write = checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
            if (read && write) {
                loadDirectory(rootDir);
            } else {
                requestPermissions(new String[]{
                        Manifest.permission.READ_EXTERNAL_STORAGE,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE
                }, REQ_PERMISSIONS);
            }
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_MANAGE_STORAGE) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()) {
                loadDirectory(rootDir);
            } else {
                Toast.makeText(this, R.string.permission_required, Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSIONS) {
            boolean granted = grantResults.length > 0;
            for (int r : grantResults) if (r != PackageManager.PERMISSION_GRANTED) granted = false;
            if (granted) {
                loadDirectory(rootDir);
            } else {
                Toast.makeText(this, R.string.permission_required, Toast.LENGTH_LONG).show();
            }
        }
    }

    // ---------- directory / category loading ----------

    private void loadDirectory(File dir) {
        currentDir = dir;
        currentCategory = null;
        java.util.ArrayList<FileItem> list = new java.util.ArrayList<>();
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.getName().startsWith(".")) continue;
                list.add(new FileItem(f));
            }
        }
        sortItems(list);
        currentItems = list;
        adapter.setItems(currentItems);
        updateBreadcrumb();
        updateStorageGauge();
        updateEmptyState();
        updateNavIcon();
        updateCategorySelection(null);
    }

    private void loadCategory(String category) {
        currentCategory = category;
        if ("downloads".equals(category)) {
            loadDirectory(new File(rootDir, "Download"));
            updateCategorySelection(null);
            return;
        }
        java.util.ArrayList<FileItem> list = new java.util.ArrayList<>();
        Set<String> exts = categoryExtensions(category);
        scanRecursive(rootDir, exts, list, 0);
        sortItems(list);
        currentItems = list;
        adapter.setItems(currentItems);
        breadcrumb.setText(categoryLabel(category));
        updateEmptyState();
        updateStorageGauge();
        updateNavIcon();
        updateCategorySelection(category);
    }

    private Set<String> categoryExtensions(String category) {
        Set<String> s = new HashSet<>();
        switch (category) {
            case "images":
                Collections.addAll(s, "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic");
                return s;
            case "videos":
                Collections.addAll(s, "mp4", "mkv", "avi", "mov", "webm", "3gp");
                return s;
            case "audio":
                Collections.addAll(s, "mp3", "wav", "flac", "ogg", "m4a", "aac");
                return s;
            case "docs":
                Collections.addAll(s, "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt");
                return s;
            case "apks":
                Collections.addAll(s, "apk");
                return s;
            default:
                return null;
        }
    }

    private String categoryLabel(String category) {
        switch (category) {
            case "images": return getString(R.string.cat_images);
            case "videos": return getString(R.string.cat_videos);
            case "audio": return getString(R.string.cat_audio);
            case "docs": return getString(R.string.cat_docs);
            case "apks": return getString(R.string.cat_apks);
            default: return getString(R.string.cat_all);
        }
    }

    private void scanRecursive(File dir, Set<String> exts, java.util.ArrayList<FileItem> out, int depth) {
        if (out.size() >= 1000 || depth > 14) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.getName().startsWith(".")) continue;
            if (f.isDirectory()) {
                scanRecursive(f, exts, out, depth + 1);
            } else if (exts == null || exts.contains(FileOps.extension(f.getName()).toLowerCase(Locale.US))) {
                out.add(new FileItem(f));
            }
            if (out.size() >= 1000) return;
        }
    }

    private void sortItems(java.util.ArrayList<FileItem> list) {
        Collections.sort(list, new Comparator<FileItem>() {
            @Override
            public int compare(FileItem a, FileItem b) {
                if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                int cmp;
                switch (sortField) {
                    case SORT_SIZE:
                        cmp = Long.compare(a.getSize(), b.getSize());
                        break;
                    case SORT_DATE:
                        cmp = Long.compare(a.getLastModified(), b.getLastModified());
                        break;
                    default:
                        cmp = a.getName().compareToIgnoreCase(b.getName());
                }
                return sortAscending ? cmp : -cmp;
            }
        });
    }

    private void performSearch(String query) {
        if (currentDir == null) return;
        if (query == null || query.trim().isEmpty()) {
            if (currentCategory != null) loadCategory(currentCategory);
            else loadDirectory(currentDir);
            return;
        }
        java.util.ArrayList<FileItem> list = new java.util.ArrayList<>();
        scanRecursive(currentDir, null, list, 0);
        java.util.ArrayList<FileItem> filtered = new java.util.ArrayList<>();
        String q = query.toLowerCase(Locale.US);
        for (FileItem it : list) {
            if (it.getName().toLowerCase(Locale.US).contains(q)) filtered.add(it);
        }
        sortItems(filtered);
        currentItems = filtered;
        adapter.setItems(currentItems);
        breadcrumb.setText(getString(R.string.search_results, query));
        updateEmptyState();
    }

    // ---------- UI updates ----------

    private void updateBreadcrumb() {
        String rootPath = rootDir.getPath();
        String path = currentDir.getPath();
        String rel;
        if (path.equals(rootPath)) {
            rel = getString(R.string.internal_storage);
        } else {
            rel = getString(R.string.internal_storage) + path.substring(rootPath.length()).replace("/", "  \u203a  ");
        }
        breadcrumb.setText(rel);
    }

    private void updateStorageGauge() {
        try {
            StatFs stat = new StatFs(Environment.getExternalStorageDirectory().getPath());
            long total = stat.getTotalBytes();
            long free = stat.getAvailableBytes();
            long used = total - free;
            int pct = total > 0 ? (int) ((used * 100) / total) : 0;
            storageBar.setProgress(pct);
            storageLabel.setText(FileOps.humanSize(used) + " / " + FileOps.humanSize(total));
        } catch (Exception ignored) {
        }
    }

    private void updateEmptyState() {
        boolean empty = currentItems.isEmpty();
        emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
        (gridMode ? gridView : listView).setVisibility(empty ? View.GONE : View.VISIBLE);
    }

    private void updateNavIcon() {
        boolean atRoot = currentCategory == null && currentDir != null && currentDir.equals(rootDir);
        if (atRoot) {
            toolbar.setNavigationIcon(null);
        } else {
            toolbar.setNavigationIcon(R.drawable.ic_back);
            toolbar.setNavigationOnClickListener(v -> onBackPressed());
        }
    }

    private void updateCategorySelection(String category) {
        for (int i = 0; i < categoryRow.getChildCount(); i++) {
            View child = categoryRow.getChildAt(i);
            Object tag = child.getTag();
            boolean selected = (tag == null && category == null) || (tag != null && tag.equals(category));
            child.setBackgroundResource(selected ? R.drawable.bg_chip_selected : R.drawable.bg_chip_unselected);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void buildCategoryChips() {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put(null, getString(R.string.cat_all));
        labels.put("images", getString(R.string.cat_images));
        labels.put("videos", getString(R.string.cat_videos));
        labels.put("audio", getString(R.string.cat_audio));
        labels.put("docs", getString(R.string.cat_docs));
        labels.put("downloads", getString(R.string.cat_downloads));
        labels.put("apks", getString(R.string.cat_apks));

        Map<String, Integer> icons = new LinkedHashMap<>();
        icons.put(null, R.drawable.ic_all_files);
        icons.put("images", R.drawable.ic_image);
        icons.put("videos", R.drawable.ic_video);
        icons.put("audio", R.drawable.ic_audio);
        icons.put("docs", R.drawable.ic_doc);
        icons.put("downloads", R.drawable.ic_download);
        icons.put("apks", R.drawable.ic_apk);

        for (final Map.Entry<String, String> e : labels.entrySet()) {
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setTag(e.getKey());
            chip.setBackgroundResource(R.drawable.bg_chip_unselected);
            chip.setPadding(dp(14), dp(9), dp(16), dp(9));

            ImageView iconView = new ImageView(this);
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(16), dp(16));
            iconLp.setMarginEnd(dp(7));
            iconView.setLayoutParams(iconLp);
            iconView.setImageResource(icons.get(e.getKey()));
            iconView.setColorFilter(getColor(R.color.text_primary));
            chip.addView(iconView);

            TextView label = new TextView(this);
            label.setText(e.getValue());
            label.setTextColor(getColor(R.color.text_primary));
            label.setTextSize(13);
            label.setTypeface(label.getTypeface(), android.graphics.Typeface.BOLD);
            chip.addView(label);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(dp(10));
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                if (e.getKey() == null) {
                    loadDirectory(rootDir);
                } else {
                    loadCategory(e.getKey());
                }
            });
            categoryRow.addView(chip);
        }
    }

    // ---------- toolbar menu ----------

    private void wireSearchView() {
        Menu menu = toolbar.getMenu();
        MenuItem searchItem = menu.findItem(R.id.action_search);
        SearchView searchView = (SearchView) searchItem.getActionView();
        if (searchView != null) {
            searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
                @Override
                public boolean onQueryTextSubmit(String query) {
                    performSearch(query);
                    return true;
                }

                @Override
                public boolean onQueryTextChange(String newText) {
                    performSearch(newText);
                    return true;
                }
            });
        }
    }

    private boolean handleToolbarItem(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_grid) {
            gridMode = !gridMode;
            adapter.setGridMode(gridMode);
            listView.setVisibility(gridMode ? View.GONE : View.VISIBLE);
            gridView.setVisibility(gridMode ? View.VISIBLE : View.GONE);
            updateEmptyState();
            return true;
        } else if (id == R.id.action_sort) {
            showSortMenu();
            return true;
        } else if (id == R.id.action_root) {
            startActivity(new Intent(this, RootExplorerActivity.class));
            return true;
        } else if (id == R.id.action_root_stuff) {
            startActivity(new Intent(this, RootToolsActivity.class));
            return true;
        }
        return false;
    }

    private void showSortMenu() {
        PopupMenu popup = new PopupMenu(this, toolbar);
        popup.getMenuInflater().inflate(R.menu.menu_sort, popup.getMenu());
        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.sort_name_asc) { sortField = SORT_NAME; sortAscending = true; }
            else if (id == R.id.sort_name_desc) { sortField = SORT_NAME; sortAscending = false; }
            else if (id == R.id.sort_size_asc) { sortField = SORT_SIZE; sortAscending = true; }
            else if (id == R.id.sort_size_desc) { sortField = SORT_SIZE; sortAscending = false; }
            else if (id == R.id.sort_date_asc) { sortField = SORT_DATE; sortAscending = true; }
            else if (id == R.id.sort_date_desc) { sortField = SORT_DATE; sortAscending = false; }
            refresh();
            return true;
        });
        popup.show();
    }

    private void refresh() {
        if (currentCategory != null) loadCategory(currentCategory);
        else if (currentDir != null) loadDirectory(currentDir);
    }

    // ---------- fab menu ----------

    private void showFabMenu() {
        PopupMenu popup = new PopupMenu(this, fab);
        popup.getMenuInflater().inflate(R.menu.menu_fab, popup.getMenu());
        MenuItem paste = popup.getMenu().findItem(R.id.action_paste);
        paste.setVisible(!clipboard.isEmpty());
        paste.setTitle(getString(R.string.paste, clipboard.size()));
        popup.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_new_folder) {
                showNewFolderDialog();
                return true;
            } else if (item.getItemId() == R.id.action_paste) {
                pasteClipboard();
                return true;
            }
            return false;
        });
        popup.show();
    }

    private void showNewFolderDialog() {
        if (currentDir == null || currentCategory != null) return;
        EditText input = new EditText(this);
        input.setHint(R.string.folder_name_hint);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        new AlertDialog.Builder(this)
                .setTitle(R.string.new_folder)
                .setView(wrapInput(input))
                .setPositiveButton(R.string.create, (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (!name.isEmpty()) {
                        File f = new File(currentDir, name);
                        f.mkdirs();
                        refresh();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private FrameLayout wrapInput(EditText input) {
        FrameLayout wrapper = new FrameLayout(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = 48;
        lp.rightMargin = 48;
        input.setLayoutParams(lp);
        wrapper.addView(input);
        return wrapper;
    }

    private void pasteClipboard() {
        if (currentDir == null || clipboard.isEmpty()) return;
        int count = 0;
        for (File f : new java.util.ArrayList<>(clipboard)) {
            boolean ok = clipboardCut ? FileOps.moveRecursive(f, currentDir) : FileOps.copyRecursive(f, currentDir);
            if (ok) count++;
        }
        if (clipboardCut) clipboard.clear();
        Toast.makeText(this, getString(R.string.pasted, count), Toast.LENGTH_SHORT).show();
        refresh();
    }

    // ---------- item interaction ----------

    @Override
    public void onItemClick(int position) {
        if (position < 0 || position >= currentItems.size()) return;
        FileItem item = currentItems.get(position);
        if (selectionMode) {
            item.selected = !item.selected;
            adapter.notifyDataSetChanged();
            updateSelectionUi();
            if (selectedCount() == 0) exitSelectionMode();
            return;
        }
        if (item.isDirectory()) {
            loadDirectory(item.file);
        } else {
            openFile(item.file);
        }
    }

    @Override
    public void onItemLongClick(int position) {
        if (position < 0 || position >= currentItems.size()) return;
        if (!selectionMode) enterSelectionMode();
        currentItems.get(position).selected = true;
        adapter.notifyDataSetChanged();
        updateSelectionUi();
    }

    private void openFile(File file) {
        if ("apk".equalsIgnoreCase(FileOps.extension(file.getName()))) { showInstallApkDialog(file); return; }
        if (FileOps.isImage(file)) { openMedia(file, ImageViewerActivity.class, FileOps::isImage); return; }
        if (FileOps.isVideo(file)) { openMedia(file, VideoPlayerActivity.class, FileOps::isVideo); return; }
        if (FileOps.isAudio(file)) { openMedia(file, AudioPlayerActivity.class, FileOps::isAudio); return; }
        try {
            Uri uri = FileOps.uriFor(this, file);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, FileOps.mimeType(file));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.no_app_found, Toast.LENGTH_SHORT).show();
        }
    }

    // ---------- apk install ----------

    private File pendingInstallFile;

    private void showInstallApkDialog(final File file) {
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_install_apk);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }
        TextView nameView = dialog.findViewById(R.id.apk_name);
        nameView.setText(file.getName());
        TextView cancelBtn = dialog.findViewById(R.id.btn_cancel);
        TextView installBtn = dialog.findViewById(R.id.btn_install);
        cancelBtn.setOnClickListener(v -> dialog.dismiss());
        installBtn.setOnClickListener(v -> {
            dialog.dismiss();
            requestInstall(file);
        });
        dialog.show();
    }

    private void requestInstall(File file) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !getPackageManager().canRequestPackageInstalls()) {
            pendingInstallFile = file;
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
                Toast.makeText(this, R.string.allow_install_source, Toast.LENGTH_LONG).show();
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, R.string.no_app_found, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        launchInstaller(file);
    }

    private void launchInstaller(File file) {
        try {
            Uri uri = FileOps.uriFor(this, file);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.no_app_found, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pendingInstallFile != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && getPackageManager().canRequestPackageInstalls()) {
            File f = pendingInstallFile;
            pendingInstallFile = null;
            launchInstaller(f);
        }
    }

    private interface FileMatch {
        boolean matches(File f);
    }

    private void openMedia(File file, Class<?> activityClass, FileMatch matcher) {
        java.util.ArrayList<String> paths = new java.util.ArrayList<>();
        int idx = 0;
        for (FileItem it : currentItems) {
            if (matcher.matches(it.file)) {
                if (it.file.equals(file)) idx = paths.size();
                paths.add(it.file.getAbsolutePath());
            }
        }
        if (paths.isEmpty()) {
            paths.add(file.getAbsolutePath());
            idx = 0;
        }
        Intent intent = new Intent(this, activityClass);
        intent.putStringArrayListExtra("paths", paths);
        intent.putExtra("index", idx);
        startActivity(intent);
    }

    private int selectedCount() {
        int n = 0;
        for (FileItem it : currentItems) if (it.selected) n++;
        return n;
    }

    private List<File> selectedFiles() {
        java.util.ArrayList<File> files = new java.util.ArrayList<>();
        for (FileItem it : currentItems) if (it.selected) files.add(it.file);
        return files;
    }

    private void enterSelectionMode() {
        selectionMode = true;
        adapter.setSelectionMode(true);
        selectionBar.setVisibility(View.VISIBLE);
        updateSelectionUi();
    }

    private void exitSelectionMode() {
        selectionMode = false;
        for (FileItem it : currentItems) it.selected = false;
        adapter.setSelectionMode(false);
        selectionBar.setVisibility(View.GONE);
        toolbar.setTitle(R.string.app_name);
    }

    private void updateSelectionUi() {
        toolbar.setTitle(getString(R.string.selected_count, selectedCount()));
    }

    // ---------- selection actions ----------

    private void startCopy() {
        clipboard.clear();
        clipboard.addAll(selectedFiles());
        clipboardCut = false;
        Toast.makeText(this, getString(R.string.copied, clipboard.size()), Toast.LENGTH_SHORT).show();
        exitSelectionMode();
    }

    private void startMove() {
        clipboard.clear();
        clipboard.addAll(selectedFiles());
        clipboardCut = true;
        Toast.makeText(this, getString(R.string.cut, clipboard.size()), Toast.LENGTH_SHORT).show();
        exitSelectionMode();
    }

    private void startRename() {
        List<File> files = selectedFiles();
        if (files.size() != 1) return;
        final File target = files.get(0);
        EditText input = new EditText(this);
        input.setText(target.getName());
        input.setSelection(input.getText().length());
        new AlertDialog.Builder(this)
                .setTitle(R.string.rename)
                .setView(wrapInput(input))
                .setPositiveButton(R.string.ok, (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (!name.isEmpty()) {
                        File dst = new File(target.getParentFile(), name);
                        if (!target.renameTo(dst)) {
                            Toast.makeText(this, R.string.rename_failed, Toast.LENGTH_SHORT).show();
                        }
                        exitSelectionMode();
                        refresh();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void startShare() {
        List<File> files = selectedFiles();
        java.util.ArrayList<Uri> uris = new java.util.ArrayList<>();
        for (File f : files) {
            if (!f.isDirectory()) uris.add(FileOps.uriFor(this, f));
        }
        if (uris.isEmpty()) return;
        Intent intent = new Intent(Intent.ACTION_SEND_MULTIPLE);
        intent.setType("*/*");
        intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.share)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.no_app_found, Toast.LENGTH_SHORT).show();
        }
        exitSelectionMode();
    }

    private void startDelete() {
        final List<File> files = selectedFiles();
        if (files.isEmpty()) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.delete)
                .setMessage(getString(R.string.delete_confirm, files.size()))
                .setPositiveButton(R.string.delete, (d, w) -> {
                    int count = 0;
                    for (File f : files) if (FileOps.deleteRecursive(f)) count++;
                    Toast.makeText(this, getString(R.string.deleted, count), Toast.LENGTH_SHORT).show();
                    exitSelectionMode();
                    refresh();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showInfo() {
        List<File> files = selectedFiles();
        if (files.isEmpty()) return;
        String message;
        if (files.size() == 1) {
            File f = files.get(0);
            String date = DateFormat.getDateTimeInstance().format(new java.util.Date(f.lastModified()));
            String type = f.isDirectory() ? "Folder" : FileOps.mimeType(f);
            message = getString(R.string.file_details, f.getName(), f.getPath(),
                    FileOps.humanSize(FileOps.sizeRecursive(f)), date, type);
        } else {
            long total = 0;
            for (File f : files) total += FileOps.sizeRecursive(f);
            message = getString(R.string.multi_details, files.size(), FileOps.humanSize(total));
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.details)
                .setMessage(message)
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    // ---------- back navigation ----------

    @Override
    public void onBackPressed() {
        if (selectionMode) {
            exitSelectionMode();
            return;
        }
        if (currentCategory != null) {
            loadDirectory(rootDir);
            return;
        }
        if (currentDir != null && !currentDir.equals(rootDir)) {
            File parent = currentDir.getParentFile();
            loadDirectory(parent != null ? parent : rootDir);
            return;
        }
        super.onBackPressed();
    }
}
