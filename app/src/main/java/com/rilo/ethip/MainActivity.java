package com.rilo.ethip;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Insets;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowInsets;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private final EthernetController controller = new EthernetController();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ProfileStore profileStore;

    private ScrollView rootScroll;
    private View rootContent;
    private TextView txtIfaceBadge;
    private Spinner spnIface;
    private ImageButton btnRefresh;

    private LinearLayout cardRootBanner;
    private TextView txtRootBanner;

    private TextView txtStatusBadge;
    private TextView txtStatusIp;
    private TextView txtStatusGw;
    private TextView txtStatusDns;
    private TextView txtStatusMode;
    private TextView txtStatusLink;
    private TextView txtStatusMac;

    private LinearLayout cardFeedback;
    private TextView txtFeedback;

    private TextView tabStatic;
    private TextView tabDhcp;
    private LinearLayout layoutStaticFields;
    private TextView txtDhcpHint;

    private EditText edtIp;
    private EditText edtPrefix;
    private TextView txtSubnetMask;
    private EditText edtGateway;
    private EditText edtDns1;
    private EditText edtDns2;

    private Button btnApply;
    private Button btnSaveProfile;
    private Button btnTestPing;

    private LinearLayout layoutProfiles;
    private TextView txtProfilesEmpty;

    private String selectedIface = "eth0";
    private List<String> knownInterfaces = new ArrayList<>();
    private boolean modeStatic = true;
    private boolean formInitialized = false;
    private boolean suppressSpinnerCallback = false;
    private boolean busy = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        profileStore = new ProfileStore(this);

        bindViews();
        applyInsets();
        setupListeners();
        renderProfiles();
        setMode(true);
        updateSubnetPreview();

        refreshStatus(true);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }

    private void bindViews() {
        rootScroll = findViewById(R.id.root_scroll);
        rootContent = findViewById(R.id.root_content);
        txtIfaceBadge = findViewById(R.id.txt_iface_badge);
        spnIface = findViewById(R.id.spn_iface);
        btnRefresh = findViewById(R.id.btn_refresh);

        cardRootBanner = findViewById(R.id.card_root_banner);
        txtRootBanner = findViewById(R.id.txt_root_banner);

        txtStatusBadge = findViewById(R.id.txt_status_badge);
        txtStatusIp = findViewById(R.id.txt_status_ip);
        txtStatusGw = findViewById(R.id.txt_status_gw);
        txtStatusDns = findViewById(R.id.txt_status_dns);
        txtStatusMode = findViewById(R.id.txt_status_mode);
        txtStatusLink = findViewById(R.id.txt_status_link);
        txtStatusMac = findViewById(R.id.txt_status_mac);

        cardFeedback = findViewById(R.id.card_feedback);
        txtFeedback = findViewById(R.id.txt_feedback);

        tabStatic = findViewById(R.id.tab_static);
        tabDhcp = findViewById(R.id.tab_dhcp);
        layoutStaticFields = findViewById(R.id.layout_static_fields);
        txtDhcpHint = findViewById(R.id.txt_dhcp_hint);

        edtIp = findViewById(R.id.edt_ip);
        edtPrefix = findViewById(R.id.edt_prefix);
        txtSubnetMask = findViewById(R.id.txt_subnet_mask);
        edtGateway = findViewById(R.id.edt_gateway);
        edtDns1 = findViewById(R.id.edt_dns1);
        edtDns2 = findViewById(R.id.edt_dns2);

        btnApply = findViewById(R.id.btn_apply);
        btnSaveProfile = findViewById(R.id.btn_save_profile);
        btnTestPing = findViewById(R.id.btn_test_ping);

        layoutProfiles = findViewById(R.id.layout_profiles);
        txtProfilesEmpty = findViewById(R.id.txt_profiles_empty);
    }

    private void applyInsets() {
        final int baseLeft = rootContent.getPaddingLeft();
        final int baseTop = rootContent.getPaddingTop();
        final int baseRight = rootContent.getPaddingRight();
        final int baseBottom = rootContent.getPaddingBottom();

        rootScroll.setOnApplyWindowInsetsListener((v, insets) -> {
            int left;
            int top;
            int right;
            int bottom;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                Insets ime = insets.getInsets(WindowInsets.Type.ime());
                left = bars.left;
                top = bars.top;
                right = bars.right;
                bottom = Math.max(bars.bottom, ime.bottom);
            } else {
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            rootContent.setPadding(baseLeft + left, baseTop + top, baseRight + right, baseBottom + bottom);
            return insets;
        });
        rootScroll.requestApplyInsets();
        rootScroll.post(() -> {
            int maxW = dp(640);
            if (rootScroll.getWidth() > maxW) {
                android.view.ViewGroup.LayoutParams lp = rootContent.getLayoutParams();
                lp.width = maxW;
                rootContent.setLayoutParams(lp);
            }
        });
    }

    private void setupListeners() {
        btnRefresh.setOnClickListener(v -> refreshStatus(false));

        tabStatic.setOnClickListener(v -> setMode(true));
        tabDhcp.setOnClickListener(v -> setMode(false));

        edtPrefix.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                updateSubnetPreview();
            }
        });

        findViewById(R.id.chip_google).setOnClickListener(v -> setDnsPreset("8.8.8.8", "8.8.4.4"));
        findViewById(R.id.chip_cloudflare).setOnClickListener(v -> setDnsPreset("1.1.1.1", "1.0.0.1"));
        findViewById(R.id.chip_adguard).setOnClickListener(v -> setDnsPreset("94.140.14.14", "94.140.15.15"));
        findViewById(R.id.chip_quad9).setOnClickListener(v -> setDnsPreset("9.9.9.9", "149.112.112.112"));

        btnApply.setOnClickListener(v -> onApplyClicked());
        btnSaveProfile.setOnClickListener(v -> showSaveProfileDialog());
        btnTestPing.setOnClickListener(v -> onTestPingClicked());

        spnIface.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (suppressSpinnerCallback || position < 0 || position >= knownInterfaces.size()) {
                    return;
                }
                String picked = knownInterfaces.get(position);
                if (!picked.equals(selectedIface)) {
                    selectedIface = picked;
                    formInitialized = false;
                    refreshStatus(true);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void setMode(boolean isStatic) {
        modeStatic = isStatic;
        if (isStatic) {
            tabStatic.setBackgroundResource(R.drawable.bg_tab_active);
            tabStatic.setTextColor(getColor(R.color.text_on_primary));
            tabDhcp.setBackgroundResource(R.drawable.bg_tab_inactive);
            tabDhcp.setTextColor(getColor(R.color.text_secondary));
            layoutStaticFields.setVisibility(View.VISIBLE);
            txtDhcpHint.setVisibility(View.GONE);
        } else {
            tabStatic.setBackgroundResource(R.drawable.bg_tab_inactive);
            tabStatic.setTextColor(getColor(R.color.text_secondary));
            tabDhcp.setBackgroundResource(R.drawable.bg_tab_active);
            tabDhcp.setTextColor(getColor(R.color.text_on_primary));
            layoutStaticFields.setVisibility(View.GONE);
            txtDhcpHint.setVisibility(View.VISIBLE);
        }
    }

    private void setDnsPreset(String d1, String d2) {
        edtDns1.setText(d1);
        edtDns2.setText(d2);
        Toast.makeText(this, "Preset DNS diterapkan ke form", Toast.LENGTH_SHORT).show();
    }

    private void updateSubnetPreview() {
        String raw = edtPrefix.getText().toString().trim();
        try {
            int p = Integer.parseInt(raw);
            if (p >= 1 && p <= 30) {
                txtSubnetMask.setText("Subnet: " + EthernetController.prefixToSubnetMask(p));
                return;
            }
        } catch (Exception ignored) {
        }
        txtSubnetMask.setText("Subnet: isi 1–30");
    }

    private void setBusy(boolean value, String applyLabel) {
        busy = value;
        btnApply.setEnabled(!value);
        btnSaveProfile.setEnabled(!value);
        btnTestPing.setEnabled(!value);
        btnRefresh.setEnabled(!value);
        btnRefresh.setAlpha(value ? 0.5f : 1.0f);
        btnApply.setText(applyLabel != null ? applyLabel : getString(R.string.btn_apply));
    }

    private void showFeedback(String message, int bgRes, int textColorRes) {
        cardFeedback.setVisibility(View.VISIBLE);
        cardFeedback.setBackgroundResource(bgRes);
        txtFeedback.setTextColor(getColor(textColorRes));
        txtFeedback.setText(message);
    }

    private void refreshStatus(boolean prefillForm) {
        if (busy) {
            return;
        }
        setBusy(true, null);
        final String targetIface = selectedIface;
        executor.execute(() -> {
            EthernetController.EthernetStatus st = controller.readStatus(targetIface);
            mainHandler.post(() -> {
                setBusy(false, null);
                renderStatus(st, prefillForm);
            });
        });
    }

    private void renderStatus(EthernetController.EthernetStatus st, boolean prefillForm) {
        selectedIface = st.iface;
        knownInterfaces = new ArrayList<>(st.interfaces);
        if (knownInterfaces.size() <= 1) {
            spnIface.setVisibility(View.GONE);
            txtIfaceBadge.setVisibility(View.VISIBLE);
            txtIfaceBadge.setText(selectedIface);
        } else {
            txtIfaceBadge.setVisibility(View.GONE);
            spnIface.setVisibility(View.VISIBLE);
            suppressSpinnerCallback = true;
            ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, knownInterfaces);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spnIface.setAdapter(adapter);
            int idx = knownInterfaces.indexOf(selectedIface);
            if (idx >= 0) {
                spnIface.setSelection(idx);
            }
            suppressSpinnerCallback = false;
        }

        if (!st.rootGranted) {
            cardRootBanner.setVisibility(View.VISIBLE);
            txtRootBanner.setText(getString(R.string.root_missing_msg));
            txtStatusBadge.setText(getString(R.string.status_no_root));
            txtStatusBadge.setBackgroundResource(R.drawable.bg_badge_warn);
            txtStatusBadge.setTextColor(getColor(R.color.badge_warn_text));
            txtStatusIp.setText("-");
            txtStatusGw.setText("-");
            txtStatusDns.setText("-");
            txtStatusMode.setText("-");
            txtStatusLink.setText("-");
            txtStatusMac.setText("-");
            return;
        }

        cardRootBanner.setVisibility(View.GONE);

        if (!st.linkUp) {
            txtStatusBadge.setText(getString(R.string.status_disconnected));
            txtStatusBadge.setBackgroundResource(R.drawable.bg_badge_err);
            txtStatusBadge.setTextColor(getColor(R.color.badge_err_text));
        } else if (st.validated) {
            txtStatusBadge.setText(getString(R.string.status_validated));
            txtStatusBadge.setBackgroundResource(R.drawable.bg_badge_ok);
            txtStatusBadge.setTextColor(getColor(R.color.badge_ok_text));
        } else {
            txtStatusBadge.setText(getString(R.string.status_no_internet));
            txtStatusBadge.setBackgroundResource(R.drawable.bg_badge_warn);
            txtStatusBadge.setTextColor(getColor(R.color.badge_warn_text));
        }

        txtStatusIp.setText(st.activeIp.isEmpty() ? "-" : st.activeIp + "/" + st.prefixLength);
        txtStatusGw.setText(st.gateway.isEmpty() ? "-" : st.gateway);
        txtStatusDns.setText(st.dnsServers.isEmpty() ? "-" : join(st.dnsServers, ", "));
        txtStatusMode.setText(st.assignment);
        txtStatusLink.setText(st.linkUp ? (st.speedMbps.isEmpty() ? "Aktif" : "Aktif (" + st.speedMbps + ")") : "Terputus");
        txtStatusMac.setText(st.mac.isEmpty() ? "-" : st.mac);

        if (prefillForm || !formInitialized) {
            if ("STATIC".equalsIgnoreCase(st.assignment)) {
                setMode(true);
            } else if ("DHCP".equalsIgnoreCase(st.assignment)) {
                setMode(false);
            }

            String ipFill = !st.savedIp.isEmpty() ? st.savedIp : st.activeIp;
            int prefixFill = !st.savedIp.isEmpty() ? st.savedPrefix : st.prefixLength;
            String gwFill = !st.savedGateway.isEmpty() ? st.savedGateway : st.gateway;
            List<String> dnsFill = !st.savedDns.isEmpty() ? st.savedDns : filterIpv4(st.dnsServers);

            if (!ipFill.isEmpty()) {
                edtIp.setText(ipFill);
                edtPrefix.setText(String.valueOf(prefixFill > 0 ? prefixFill : 24));
            }
            if (!gwFill.isEmpty()) {
                edtGateway.setText(gwFill);
            }
            if (!dnsFill.isEmpty()) {
                edtDns1.setText(dnsFill.get(0));
                edtDns2.setText(dnsFill.size() > 1 ? dnsFill.get(1) : "");
            } else if (edtDns1.getText().toString().trim().isEmpty()) {
                edtDns1.setText("8.8.8.8");
                edtDns2.setText("1.1.1.1");
            }
            formInitialized = true;
        }
    }

    private void onApplyClicked() {
        if (busy) {
            return;
        }
        final String iface = selectedIface;
        if (!modeStatic) {
            setBusy(true, "Menerapkan DHCP...");
            executor.execute(() -> {
                EthernetController.ApplyResult res = controller.applyDhcp(iface);
                if (res.success) {
                    sleepQuiet(2500);
                }
                EthernetController.EthernetStatus after = res.success ? controller.readStatus(iface) : null;
                mainHandler.post(() -> {
                    setBusy(false, null);
                    showApplyResult(res, after);
                });
            });
            return;
        }

        final String ip = edtIp.getText().toString().trim();
        final String prefixStr = edtPrefix.getText().toString().trim();
        final String gw = edtGateway.getText().toString().trim();
        final String dns1 = edtDns1.getText().toString().trim();
        final String dns2 = edtDns2.getText().toString().trim();

        int prefix;
        try {
            prefix = Integer.parseInt(prefixStr);
        } catch (Exception e) {
            showFeedback("Prefix tidak valid. Isi angka antara 1 sampai 30 (umumnya 24).", R.drawable.bg_badge_err, R.color.badge_err_text);
            return;
        }

        if (!EthernetController.isValidIpv4(ip)) {
            showFeedback("Alamat IP tidak valid (contoh: 192.168.1.200).", R.drawable.bg_badge_err, R.color.badge_err_text);
            return;
        }
        if (prefix < 1 || prefix > 30) {
            showFeedback("Prefix harus antara 1 sampai 30 (umumnya 24).", R.drawable.bg_badge_err, R.color.badge_err_text);
            return;
        }
        if (!EthernetController.isValidIpv4(gw)) {
            showFeedback("Gateway tidak valid (contoh: 192.168.1.1).", R.drawable.bg_badge_err, R.color.badge_err_text);
            return;
        }
        if (!EthernetController.isValidIpv4(dns1)) {
            showFeedback("DNS 1 wajib diisi dengan IPv4 valid (contoh: 8.8.8.8).", R.drawable.bg_badge_err, R.color.badge_err_text);
            return;
        }
        if (!dns2.isEmpty() && !EthernetController.isValidIpv4(dns2)) {
            showFeedback("DNS 2 tidak valid (kosongkan atau isi IPv4 valid).", R.drawable.bg_badge_err, R.color.badge_err_text);
            return;
        }

        setBusy(true, "Menerapkan...");
        executor.execute(() -> {
            EthernetController.ApplyResult res = controller.applyStatic(iface, ip, prefix, gw, dns1, dns2);
            if (res.success) {
                sleepQuiet(2500);
            }
            EthernetController.EthernetStatus after = res.success ? controller.readStatus(iface) : null;
            mainHandler.post(() -> {
                setBusy(false, null);
                showApplyResult(res, after);
            });
        });
    }

    private void showApplyResult(EthernetController.ApplyResult res, EthernetController.EthernetStatus after) {
        if (res.success) {
            showFeedback(res.message, R.drawable.bg_badge_ok, R.color.badge_ok_text);
            if (after != null) {
                renderStatus(after, false);
            }
        } else {
            String msg = res.rawOutput.isEmpty() ? res.message : res.message + "\n" + res.rawOutput;
            showFeedback(msg, R.drawable.bg_badge_err, R.color.badge_err_text);
        }
    }

    private void onTestPingClicked() {
        if (busy) {
            return;
        }
        String gwInput = edtGateway.getText().toString().trim();
        final String gw = EthernetController.isValidIpv4(gwInput) ? gwInput : txtStatusGw.getText().toString().trim();
        setBusy(true, "Menguji...");
        showFeedback("Menguji ping ke Gateway, 8.8.8.8, dan google.com...", R.drawable.bg_badge_warn, R.color.badge_warn_text);

        executor.execute(() -> {
            EthernetController.PingTestResult ping = controller.testConnectivity(gw);
            mainHandler.post(() -> {
                setBusy(false, null);
                if (!ping.rootGranted) {
                    showFeedback(getString(R.string.root_missing_msg), R.drawable.bg_badge_warn, R.color.badge_warn_text);
                    return;
                }
                boolean allOk = true;
                StringBuilder sb = new StringBuilder("Hasil Tes Koneksi:\n");
                for (EthernetController.PingItem item : ping.items) {
                    if (!item.ok) {
                        allOk = false;
                    }
                    sb.append(item.ok ? "✓ " : "✗ ")
                            .append(item.label)
                            .append(" (").append(item.target).append("): ")
                            .append(item.detail).append('\n');
                }
                showFeedback(sb.toString().trim(),
                        allOk ? R.drawable.bg_badge_ok : R.drawable.bg_badge_warn,
                        allOk ? R.color.badge_ok_text : R.color.badge_warn_text);
            });
        });
    }

    private void showSaveProfileDialog() {
        final EditText input = new EditText(this);
        input.setHint("Contoh: Kantor, Rumah, Lab");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        int pad = dp(20);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(pad, dp(12), pad, 0);
        box.addView(input, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle("Simpan Profil")
                .setMessage(modeStatic ? "Simpan konfigurasi Static IP saat ini." : "Simpan konfigurasi DHCP.")
                .setView(box)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Simpan", (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        Toast.makeText(this, "Nama profil tidak boleh kosong", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (!modeStatic) {
                        profileStore.save(new ProfileStore.EthProfile("", name, false, "", 24, "", "", ""));
                        renderProfiles();
                        Toast.makeText(this, "Profil DHCP disimpan", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String ip = edtIp.getText().toString().trim();
                    String gw = edtGateway.getText().toString().trim();
                    String d1 = edtDns1.getText().toString().trim();
                    String d2 = edtDns2.getText().toString().trim();
                    int prefix = 24;
                    try {
                        prefix = Integer.parseInt(edtPrefix.getText().toString().trim());
                    } catch (Exception ignored) {
                    }
                    if (!EthernetController.isValidIpv4(ip) || !EthernetController.isValidIpv4(gw)
                            || !EthernetController.isValidIpv4(d1) || (!d2.isEmpty() && !EthernetController.isValidIpv4(d2))
                            || prefix < 1 || prefix > 30) {
                        Toast.makeText(this, "Periksa IP/Prefix/Gateway/DNS sebelum menyimpan", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    profileStore.save(new ProfileStore.EthProfile("", name, true, ip, prefix, gw, d1, d2));
                    renderProfiles();
                    Toast.makeText(this, "Profil \"" + name + "\" disimpan", Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void renderProfiles() {
        layoutProfiles.removeAllViews();
        List<ProfileStore.EthProfile> list = profileStore.loadAll();
        if (list.isEmpty()) {
            txtProfilesEmpty.setVisibility(View.VISIBLE);
            return;
        }
        txtProfilesEmpty.setVisibility(View.GONE);
        LayoutInflater inflater = LayoutInflater.from(this);
        for (ProfileStore.EthProfile p : list) {
            View row = inflater.inflate(R.layout.item_profile, layoutProfiles, false);
            TextView txtName = row.findViewById(R.id.txt_profile_name);
            TextView txtDetail = row.findViewById(R.id.txt_profile_detail);
            View btnDelete = row.findViewById(R.id.btn_profile_delete);

            txtName.setText(p.name);
            txtDetail.setText(p.summary());

            row.setOnClickListener(v -> {
                setMode(p.isStatic);
                if (p.isStatic) {
                    edtIp.setText(p.ip);
                    edtPrefix.setText(String.valueOf(p.prefix));
                    edtGateway.setText(p.gateway);
                    edtDns1.setText(p.dns1);
                    edtDns2.setText(p.dns2);
                }
                Toast.makeText(this, "Profil \"" + p.name + "\" dimuat. Tekan Terapkan.", Toast.LENGTH_SHORT).show();
            });

            btnDelete.setOnClickListener(v -> {
                profileStore.delete(p.id);
                renderProfiles();
            });

            layoutProfiles.addView(row);
        }
    }

    private static List<String> filterIpv4(List<String> list) {
        List<String> out = new ArrayList<>();
        for (String s : list) {
            if (EthernetController.isValidIpv4(s)) {
                out.add(s);
            }
        }
        return out;
    }

    private static String join(List<String> list, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) {
                sb.append(sep);
            }
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    private static void sleepQuiet(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
