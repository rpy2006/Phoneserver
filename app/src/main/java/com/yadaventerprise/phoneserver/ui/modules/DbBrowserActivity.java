package com.yadaventerprise.phoneserver.ui.modules;

import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.database.DatabaseManager;
import com.yadaventerprise.phoneserver.data.database.Records;
import com.yadaventerprise.phoneserver.data.modules.dbbrowser.DbBrowserPolicy;
import com.yadaventerprise.phoneserver.data.modules.dbbrowser.DbBrowserStore;
import com.yadaventerprise.phoneserver.data.modules.dbbrowser.SavedQuery;
import com.yadaventerprise.phoneserver.data.storage.ProjectStore;
import java.util.ArrayList;
import java.util.List;

/** Local database browser: lists projects/DBs/tables and runs guarded read-only queries. */
public class DbBrowserActivity extends AppCompatActivity {

    private Spinner projectSpinner;
    private Spinner dbSpinner;
    private EditText sqlInput;
    private EditText queryNameInput;
    private TextView schemaText;
    private TextView resultText;
    private final List<Records.ProjectRecord> projects = new ArrayList<>();
    private final List<Records.DbRecord> dbs = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_db_browser);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        projectSpinner = findViewById(R.id.db_project_spinner);
        dbSpinner = findViewById(R.id.db_name_spinner);
        sqlInput = findViewById(R.id.db_sql_input);
        queryNameInput = findViewById(R.id.db_query_name);
        schemaText = findViewById(R.id.db_schema_text);
        resultText = findViewById(R.id.db_result_text);

        findViewById(R.id.db_load).setOnClickListener(v -> loadDbs());
        findViewById(R.id.db_show_schema).setOnClickListener(v -> showSchema());
        findViewById(R.id.db_run).setOnClickListener(v -> runQuery());
        findViewById(R.id.db_save_query).setOnClickListener(v -> saveQuery());
        findViewById(R.id.db_load_saved).setOnClickListener(v -> loadSaved());
        loadProjects();
    }

    private void loadProjects() {
        new Thread(() -> {
            List<Records.ProjectRecord> list = ProjectStore.list(getApplicationContext());
            runOnUiThread(() -> {
                if (isFinishing()) return;
                projects.clear(); projects.addAll(list);
                List<String> names = new ArrayList<>();
                for (Records.ProjectRecord p : projects) names.add(p.name + " (" + p.id + ")");
                if (names.isEmpty()) names.add("No projects");
                projectSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
            });
        }).start();
    }

    private Records.ProjectRecord selectedProject() {
        int i = projectSpinner.getSelectedItemPosition();
        return (i >= 0 && i < projects.size()) ? projects.get(i) : null;
    }
    private Records.DbRecord selectedDb() {
        int i = dbSpinner.getSelectedItemPosition();
        return (i >= 0 && i < dbs.size()) ? dbs.get(i) : null;
    }

    private void loadDbs() {
        Records.ProjectRecord p = selectedProject();
        if (p == null) { Toast.makeText(this, "No project selected", Toast.LENGTH_SHORT).show(); return; }
        new Thread(() -> {
            try {
                List<Records.DbRecord> list = DatabaseManager.list(getApplicationContext(), p.id);
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    dbs.clear(); dbs.addAll(list);
                    List<String> names = new ArrayList<>();
                    for (Records.DbRecord d : dbs) names.add(d.name);
                    if (names.isEmpty()) names.add("No databases");
                    dbSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
                    schemaText.setText("Loaded " + dbs.size() + " database(s). Select one and tap Schema.");
                });
            } catch (Exception e) {
                runOnUiThread(() -> { if (!isFinishing()) Toast.makeText(this, "Failed to load databases", Toast.LENGTH_SHORT).show(); });
            }
        }).start();
    }

    private void showSchema() {
        Records.ProjectRecord p = selectedProject();
        Records.DbRecord d = selectedDb();
        if (p == null || d == null) { Toast.makeText(this, "Select project and database", Toast.LENGTH_SHORT).show(); return; }
        new Thread(() -> {
            try {
                List<Records.TableInfo> tables = DatabaseManager.listTables(getApplicationContext(), p.id, d.name);
                StringBuilder sb = new StringBuilder();
                sb.append("Database: ").append(d.name).append("\n");
                for (Records.TableInfo t : tables) {
                    sb.append("\n[").append(t.name).append("] rows=").append(t.rowCount).append("\n");
                    Records.TableInfo full = DatabaseManager.tableInfo(getApplicationContext(), p.id, d.name, t.name);
                    if (full != null && full.columns != null) {
                        for (Records.ColumnInfo c : full.columns) {
                            sb.append(" - ").append(c.name).append(" ").append(c.type == null ? "" : c.type);
                            if (c.primaryKey) sb.append(" PK");
                            if (c.notNull) sb.append(" NOT NULL");
                            sb.append("\n");
                        }
                    }
                }
                if (tables.isEmpty()) sb.append("(no tables)");
                String text = sb.toString();
                runOnUiThread(() -> { if (!isFinishing()) schemaText.setText(text); });
            } catch (Exception e) {
                runOnUiThread(() -> { if (!isFinishing()) Toast.makeText(this, "Failed to load schema", Toast.LENGTH_SHORT).show(); });
            }
        }).start();
    }

    private void runQuery() {
        Records.ProjectRecord p = selectedProject();
        Records.DbRecord d = selectedDb();
        if (p == null || d == null) { Toast.makeText(this, "Select project and database", Toast.LENGTH_SHORT).show(); return; }
        String sql = sqlInput.getText() == null ? "" : sqlInput.getText().toString();
        String err = DbBrowserPolicy.validateSql(sql, false);
        if (err != null) { Toast.makeText(this, err, Toast.LENGTH_SHORT).show(); return; }
        new Thread(() -> {
            try {
                Records.QueryResult r = DatabaseManager.execute(getApplicationContext(), p.id, d.name, sql, null, Integer.valueOf(100), Integer.valueOf(0), null, false);
                StringBuilder sb = new StringBuilder();
                sb.append(r.isSelect ? "Rows" : "Write").append(" · ").append(r.durationMs).append("ms");
                if (r.truncated) sb.append(" · truncated");
                sb.append("\n");
                if (r.columns != null && !r.columns.isEmpty()) {
                    for (int i = 0; i < r.columns.size(); i++) { if (i > 0) sb.append(" | "); sb.append(r.columns.get(i)); }
                    sb.append("\n");
                    sb.append("--------------------------------\n");
                }
                if (r.rows != null) {
                    for (List<Object> row : r.rows) {
                        for (int i = 0; i < row.size(); i++) { if (i > 0) sb.append(" | "); sb.append(String.valueOf(row.get(i))); }
                        sb.append("\n");
                    }
                }
                if (!r.isSelect) sb.append("rowsAffected=").append(r.rowsAffected).append("\n");
                String text = sb.toString();
                runOnUiThread(() -> { if (!isFinishing()) resultText.setText(text); });
            } catch (Exception e) {
                String msg = e.getMessage() == null ? "Query failed" : e.getMessage();
                runOnUiThread(() -> { if (!isFinishing()) resultText.setText(msg); });
            }
        }).start();
    }

    private void saveQuery() {
        Records.ProjectRecord p = selectedProject();
        Records.DbRecord d = selectedDb();
        if (p == null) { Toast.makeText(this, "Select project", Toast.LENGTH_SHORT).show(); return; }
        String name = queryNameInput.getText() == null ? "" : queryNameInput.getText().toString();
        String sql = sqlInput.getText() == null ? "" : sqlInput.getText().toString();
        String err = DbBrowserPolicy.validateSql(sql, false);
        if (err != null) { Toast.makeText(this, err, Toast.LENGTH_SHORT).show(); return; }
        new Thread(() -> {
            try {
                SavedQuery q = SavedQuery.create(p.id, d == null ? "" : d.name, name, sql, true, System.currentTimeMillis());
                if (q.name.isEmpty()) { runOnUiThread(() -> Toast.makeText(this, "Query name required", Toast.LENGTH_SHORT).show()); return; }
                boolean ok = DbBrowserStore.get(getApplicationContext()).save(q);
                runOnUiThread(() -> Toast.makeText(this, ok ? "Saved query" : "Query limit reached", Toast.LENGTH_SHORT).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Save failed", Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void loadSaved() {
        Records.ProjectRecord p = selectedProject();
        if (p == null) { Toast.makeText(this, "Select project", Toast.LENGTH_SHORT).show(); return; }
        new Thread(() -> {
            List<SavedQuery> all = DbBrowserStore.get(getApplicationContext()).list();
            SavedQuery found = null;
            for (SavedQuery q : all) { if (p.id.equals(q.projectId)) { found = q; break; } }
            SavedQuery pick = found;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (pick == null) { Toast.makeText(this, "No saved query for this project", Toast.LENGTH_SHORT).show(); return; }
                queryNameInput.setText(pick.name);
                sqlInput.setText(pick.sql);
                Toast.makeText(this, "Loaded: " + pick.name, Toast.LENGTH_SHORT).show();
            });
        }).start();
    }
}
