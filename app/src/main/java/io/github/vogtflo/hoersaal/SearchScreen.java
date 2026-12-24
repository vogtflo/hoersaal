package io.github.vogtflo.hoersaal;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;
import org.json.*;

// Search tab; the last query and results survive tab switches.
class SearchScreen {
    private final MainActivity act;
    private List<MainActivity.Item> lastResults = new ArrayList<>();
    private String lastQuery = "", doneQuery = ""; // doneQuery: what lastResults belong to
    private boolean failed;
    private int seq;
    private Runnable pendingSearch;

    SearchScreen(MainActivity act) { this.act = act; }


    View build() {
        LinearLayout col = act.column();
        LinearLayout box = new LinearLayout(act);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackground(Ui.rect(act, Ui.SURF, 10));
        box.setPadding(act.dp(12), 0, act.dp(12), 0);
        EditText e = new EditText(act);
        e.setHint("Search lectures, courses, speakers");
        e.setHintTextColor(Ui.MUTED);
        e.setTextColor(Ui.WHITE);
        e.setSingleLine();
        e.setBackground(null);
        e.setText(lastQuery);
        e.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        box.addView(Ui.icon(act, R.drawable.ic_search, 22, Ui.MUTED));
        box.addView(e, new LinearLayout.LayoutParams(0, act.dp(48), 1));
        LinearLayout results = act.column();
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, act.dp(48));
        bp.setMargins(act.dp(16), act.dp(4), act.dp(16), act.dp(8));
        col.addView(box, bp);
        col.addView(results);
        fillResults(results);
        e.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) {
                act.ui.removeCallbacks(pendingSearch);
                String q = s.toString().trim();
                pendingSearch = () -> runSearch(q, results);
                act.ui.postDelayed(pendingSearch, 450);
            }
        });
        e.setOnEditorActionListener((v, actionId, ev) -> { runSearch(e.getText().toString().trim(), results); return true; });
        if (lastQuery.isEmpty()) {
            e.requestFocus();
            act.ui.postDelayed(() -> ((InputMethodManager) act.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)).showSoftInput(e, 0), 300);
        }
        return act.scroll(col);
    }

    private void runSearch(String q, LinearLayout results) {
        lastQuery = q;
        int my = ++seq; // also drops the answer of an older, slower query
        failed = false;
        if (q.length() < 2 || q.equals(doneQuery)) { fillResults(results); return; }
        fillResults(results);
        act.io.execute(() -> {
            try {
                List<MainActivity.Item> l = MainActivity.parse(Api.search(q, null, null));
                act.ui.post(() -> { if (my == seq) { doneQuery = q; lastResults = l; fillResults(results); } });
            } catch (Exception ex) {
                act.toast("Search failed: " + ex.getMessage());
                act.ui.post(() -> { if (my == seq) { failed = true; fillResults(results); } });
            }
        });
    }

    private void fillResults(LinearLayout box) {
        box.removeAllViews();
        if (lastQuery.length() < 2) box.addView(act.deptGrid());
        else if (!lastQuery.equals(doneQuery)) box.addView(act.empty(failed ? "Search failed" : "Searching…",
            failed ? "Press search on the keyboard to try again." : ""));
        else if (lastResults.isEmpty()) box.addView(act.empty("No results", "Nothing found for \"" + lastQuery + "\"."));
        else for (int i = 0; i < lastResults.size(); i++) box.addView(act.listRow(lastResults.get(i), null, i));
    }
}
