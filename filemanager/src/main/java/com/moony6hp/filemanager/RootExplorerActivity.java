package com.moony6hp.filemanager;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.Toolbar;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class RootExplorerActivity extends Activity implements RootFileAdapter.Listener {

    private Toolbar toolbar;
    private TextView breadcrumb;
    private ListView listView;
    private View emptyView;
    private ProgressBar loading;
    private ImageButton fab;
    private LinearLayout selectionBar;

    private RootFileAdapter adapter;
    private List<RootFileItem> currentItems = new ArrayList<>();
    private String currentPath = "/";
    private boolean selectionMode = false;

    private final List<String> clipboard = new ArrayList<>();
    private boolean clipboardCut = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_root_explorer);

        toolbar = findViewById(R.id.toolbar);
        breadcrumb = findViewById(R.id.breadcrumb);
        listView = findViewById(R.id.list_view);
        emptyView = findViewById(R.id.empty_view);
        loading = findViewById(R.id.loading);
        fab = findViewById(R.id.fab);
        selectionBar = findViewById(R.id.selection_bar);

        toolbar.setTitle(R.string.root_explorer_title);
        toolbar.setNavigationIcon(R.drawable.ic_back);
        toolbar.setNavigationOnClickListener(v -> onBackPressed());

        adapter = new RootFileAdapter(this, currentItems, this);
        listView.setAdapter(adapter);

        fab.setOnClickListener(v -> showFabMenu());
        findViewById(R.id.action_copy).setOnClickListener(v -> startCopy());
        findViewById(R.id.action_move).setOnClickListener(v -> startMove());
        findViewById(R.id.action_rename).setOnClickListener(v -> startRename());
        findViewById(R.id.action_delete).setOnClickListener(v -> startDelete());

        ensureRoot();
    }

    private void ensureRoot() {
        if (RootShell.isGranted()) {
            loadDirectory("/");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.root_access_title)
                .setMessage(R.string.root_access_message)
                .setPositiveButton(R.string.grant, (d, w) -> requestRoot())
                .setNegativeButton(R.string.cancel, (d, w) -> finish())
                .setOnCancelListener(d -> finish())
                .show();
    }

    private void requestRoot() {
        loading.setVisibility(View.VISIBLE);
        new Thread(() -> {
            boolean ok = RootShell.requestRoot();
            runOnUiThread(() -> {
                loading.setVisibility(View.GONE);
                if (ok) {
                    loadDirectory("/");
                } else {
                    Toast.makeText(this, R.string.root_access_denied, Toast.LENGTH_LONG).show();
                    finish();
                }
            });
        }).start();
    }

    // ---------- directory listing ----------

    private void loadDirectory(final String path) {
        currentPath = path;
        breadcrumb.setText(path);
        loading.setVisibility(View.VISIBLE);
        new Thread(() -> {
            List<String> lines = RootShell.exec(listCommand(path));
            final List<RootFileItem> items = parseListing(lines, path);
            runOnUiThread(() -> {
                loading.setVisibility(View.GONE);
                currentItems = items;
                adapter.setItems(currentItems);
                emptyView.setVisibility(currentItems.isEmpty() ? View.VISIBLE : View.GONE);
                listView.setVisibility(currentItems.isEmpty() ? View.GONE : View.VISIBLE);
            });
        }).start();
    }

    private void refresh() {
        loadDirectory(currentPath);
    }

    private String listCommand(String path) {
        String p = RootShell.quote(path);
        return "for f in " + p + "/* " + p + "/.*; do " +
                "[ -e \"$f\" ] || [ -L \"$f\" ] || continue; " +
                "bn=$(basename \"$f\"); " +
                "[ \"$bn\" = \".\" ] && continue; " +
                "[ \"$bn\" = \"..\" ] && continue; " +
                "if [ -d \"$f\" ]; then d=1; sz=0; else d=0; sz=$(stat -c %s \"$f\" 2>/dev/null || echo 0); fi; " +
                "mt=$(stat -c %Y \"$f\" 2>/dev/null || echo 0); " +
                "echo \"$d|$sz|$mt|$bn\"; " +
                "done";
    }

    private List<RootFileItem> parseListing(List<String> lines, String basePath) {
        List<RootFileItem> result = new ArrayList<>();
        for (String line : lines) {
            String[] parts = line.split("\\|", 4);
            if (parts.length < 4) continue;
            boolean isDir = "1".equals(parts[0]);
            long size = parseLongSafe(parts[1]);
            long mtime = parseLongSafe(parts[2]);
            String name = parts[3];
            String childPath = basePath.endsWith("/") ? basePath + name : basePath + "/" + name;
            result.add(new RootFileItem(name, childPath, isDir, size, mtime));
        }
        Collections.sort(result, (a, b) -> {
            if (a.isDirectory != b.isDirectory) return a.isDirectory ? -1 : 1;
            return a.name.compareToIgnoreCase(b.name);
        });
        return result;
    }

    private long parseLongSafe(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return 0L;
        }
    }

    private String parentOf(String path) {
        if ("/".equals(path)) return "/";
        int idx = path.lastIndexOf('/');
        if (idx <= 0) return "/";
        return path.substring(0, idx);
    }

    private String extOf(String name) {
        int dot = name.lastIndexOf('.');
        return (dot > 0 && dot < name.length() - 1) ? name.substring(dot + 1).toLowerCase(Locale.US) : "";
    }

    // ---------- item interaction ----------

    @Override
    public void onItemClick(int position) {
        if (position < 0 || position >= currentItems.size()) return;
        RootFileItem item = currentItems.get(position);
        if (selectionMode) {
            item.selected = !item.selected;
            adapter.notifyDataSetChanged();
            updateSelectionUi();
            if (selectedCount() == 0) exitSelectionMode();
            return;
        }
        if (item.isDirectory) {
            loadDirectory(item.path);
        } else {
            openRootFile(item);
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

    private void openRootFile(RootFileItem item) {
        String ext = extOf(item.name);
        boolean media = FileOps.IMAGE_EXTENSIONS.contains(ext) || FileOps.VIDEO_EXTENSIONS.contains(ext) || FileOps.AUDIO_EXTENSIONS.contains(ext);
        boolean apk = "apk".equals(ext);
        if (!media && !apk) {
            Toast.makeText(this, R.string.root_cannot_preview, Toast.LENGTH_SHORT).show();
            return;
        }
        loading.setVisibility(View.VISIBLE);
        new Thread(() -> {
            File cacheDir = new File(getCacheDir(), "root_tmp");
            cacheDir.mkdirs();
            final File dest = new File(cacheDir, item.name);
            RootShell.exec("cat " + RootShell.quote(item.path) + " > " + RootShell.quote(dest.getAbsolutePath()) + " 2>/dev/null; chmod 666 " + RootShell.quote(dest.getAbsolutePath()));
            final boolean ok = dest.exists() && dest.length() > 0;
            runOnUiThread(() -> {
                loading.setVisibility(View.GONE);
                if (!ok) {
                    Toast.makeText(this, R.string.cannot_load_image, Toast.LENGTH_SHORT).show();
                    return;
                }
                if (apk) {
                    showInstallApkDialog(dest);
                } else {
                    Class<?> cls = FileOps.IMAGE_EXTENSIONS.contains(ext) ? ImageViewerActivity.class
                            : FileOps.VIDEO_EXTENSIONS.contains(ext) ? VideoPlayerActivity.class
                            : AudioPlayerActivity.class;
                    ArrayList<String> paths = new ArrayList<>();
                    paths.add(dest.getAbsolutePath());
                    Intent intent = new Intent(this, cls);
                    intent.putStringArrayListExtra("paths", paths);
                    intent.putExtra("index", 0);
                    startActivity(intent);
                }
            });
        }).start();
    }

    // ---------- apk install (local copy) ----------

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

    // ---------- fab / new folder / paste ----------

    private void showFabMenu() {
        PopupMenu popup = new PopupMenu(this, fab);
        popup.getMenuInflater().inflate(R.menu.menu_fab, popup.getMenu());
        android.view.MenuItem paste = popup.getMenu().findItem(R.id.action_paste);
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

    private void showNewFolderDialog() {
        final EditText input = new EditText(this);
        input.setHint(R.string.folder_name_hint);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        new AlertDialog.Builder(this)
                .setTitle(R.string.new_folder)
                .setView(wrapInput(input))
                .setPositiveButton(R.string.create, (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) return;
                    final String target = currentPath + (currentPath.endsWith("/") ? "" : "/") + name;
                    runRootOp("mkdir -p " + RootShell.quote(target));
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void pasteClipboard() {
        if (clipboard.isEmpty()) return;
        StringBuilder cmd = new StringBuilder();
        for (String src : clipboard) {
            cmd.append(clipboardCut ? "mv " : "cp -r ")
                    .append(RootShell.quote(src)).append(' ')
                    .append(RootShell.quote(currentPath)).append("; ");
        }
        if (clipboardCut) clipboard.clear();
        runRootOp(cmd.toString());
    }

    private void runRootOp(final String command) {
        loading.setVisibility(View.VISIBLE);
        new Thread(() -> {
            RootShell.exec(command);
            runOnUiThread(this::refresh);
        }).start();
    }

    // ---------- selection ----------

    private int selectedCount() {
        int n = 0;
        for (RootFileItem it : currentItems) if (it.selected) n++;
        return n;
    }

    private List<RootFileItem> selectedItems() {
        List<RootFileItem> list = new ArrayList<>();
        for (RootFileItem it : currentItems) if (it.selected) list.add(it);
        return list;
    }

    private void enterSelectionMode() {
        selectionMode = true;
        adapter.setSelectionMode(true);
        selectionBar.setVisibility(View.VISIBLE);
        updateSelectionUi();
    }

    private void exitSelectionMode() {
        selectionMode = false;
        for (RootFileItem it : currentItems) it.selected = false;
        adapter.setSelectionMode(false);
        selectionBar.setVisibility(View.GONE);
        toolbar.setTitle(R.string.root_explorer_title);
    }

    private void updateSelectionUi() {
        toolbar.setTitle(getString(R.string.selected_count, selectedCount()));
    }

    private void startCopy() {
        clipboard.clear();
        for (RootFileItem it : selectedItems()) clipboard.add(it.path);
        clipboardCut = false;
        Toast.makeText(this, getString(R.string.copied, clipboard.size()), Toast.LENGTH_SHORT).show();
        exitSelectionMode();
    }

    private void startMove() {
        clipboard.clear();
        for (RootFileItem it : selectedItems()) clipboard.add(it.path);
        clipboardCut = true;
        Toast.makeText(this, getString(R.string.cut, clipboard.size()), Toast.LENGTH_SHORT).show();
        exitSelectionMode();
    }

    private void startRename() {
        List<RootFileItem> items = selectedItems();
        if (items.size() != 1) return;
        final RootFileItem target = items.get(0);
        final EditText input = new EditText(this);
        input.setText(target.name);
        input.setSelection(input.getText().length());
        new AlertDialog.Builder(this)
                .setTitle(R.string.rename)
                .setView(wrapInput(input))
                .setPositiveButton(R.string.ok, (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) return;
                    String parent = parentOf(target.path);
                    String dest = parent + (parent.endsWith("/") ? "" : "/") + name;
                    exitSelectionMode();
                    runRootOp("mv " + RootShell.quote(target.path) + " " + RootShell.quote(dest));
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void startDelete() {
        final List<RootFileItem> items = selectedItems();
        if (items.isEmpty()) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.delete)
                .setMessage(getString(R.string.delete_confirm, items.size()))
                .setPositiveButton(R.string.delete, (d, w) -> {
                    StringBuilder cmd = new StringBuilder();
                    for (RootFileItem it : items) cmd.append("rm -rf ").append(RootShell.quote(it.path)).append("; ");
                    exitSelectionMode();
                    runRootOp(cmd.toString());
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ---------- back navigation ----------

    @Override
    public void onBackPressed() {
        if (selectionMode) {
            exitSelectionMode();
            return;
        }
        if (!"/".equals(currentPath)) {
            loadDirectory(parentOf(currentPath));
            return;
        }
        super.onBackPressed();
    }
}
