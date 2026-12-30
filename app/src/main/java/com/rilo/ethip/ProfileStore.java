package com.rilo.ethip;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class ProfileStore {

    private static final String PREFS_NAME = "eth_ip_profiles";
    private static final String KEY_PROFILES = "profiles_json";

    public static final class EthProfile {
        public final String id;
        public final String name;
        public final boolean isStatic;
        public final String ip;
        public final int prefix;
        public final String gateway;
        public final String dns1;
        public final String dns2;

        public EthProfile(String id, String name, boolean isStatic,
                          String ip, int prefix, String gateway,
                          String dns1, String dns2) {
            this.id = (id == null || id.isEmpty()) ? UUID.randomUUID().toString() : id;
            this.name = name != null ? name.trim() : "";
            this.isStatic = isStatic;
            this.ip = ip != null ? ip.trim() : "";
            this.prefix = prefix;
            this.gateway = gateway != null ? gateway.trim() : "";
            this.dns1 = dns1 != null ? dns1.trim() : "";
            this.dns2 = dns2 != null ? dns2.trim() : "";
        }

        public String summary() {
            if (!isStatic) {
                return "Mode DHCP (Otomatis)";
            }
            String dnsText = dns2.isEmpty() ? dns1 : dns1 + ", " + dns2;
            return ip + "/" + prefix + "  ·  GW " + gateway + "  ·  DNS " + dnsText;
        }
    }

    private final SharedPreferences prefs;

    public ProfileStore(Context context) {
        this.prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public List<EthProfile> loadAll() {
        List<EthProfile> list = new ArrayList<>();
        String raw = prefs.getString(KEY_PROFILES, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                list.add(new EthProfile(
                        o.optString("id", ""),
                        o.optString("name", "Profil"),
                        o.optBoolean("isStatic", true),
                        o.optString("ip", ""),
                        o.optInt("prefix", 24),
                        o.optString("gateway", ""),
                        o.optString("dns1", ""),
                        o.optString("dns2", "")
                ));
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    public void save(EthProfile profile) {
        List<EthProfile> list = loadAll();
        boolean replaced = false;
        for (int i = 0; i < list.size(); i++) {
            EthProfile existing = list.get(i);
            if (existing.id.equals(profile.id) || existing.name.equalsIgnoreCase(profile.name)) {
                list.set(i, new EthProfile(existing.id, profile.name, profile.isStatic,
                        profile.ip, profile.prefix, profile.gateway, profile.dns1, profile.dns2));
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            list.add(0, profile);
        }
        persist(list);
    }

    public void delete(String id) {
        List<EthProfile> list = loadAll();
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).id.equals(id)) {
                list.remove(i);
            }
        }
        persist(list);
    }

    private void persist(List<EthProfile> list) {
        JSONArray arr = new JSONArray();
        try {
            for (EthProfile p : list) {
                JSONObject o = new JSONObject();
                o.put("id", p.id);
                o.put("name", p.name);
                o.put("isStatic", p.isStatic);
                o.put("ip", p.ip);
                o.put("prefix", p.prefix);
                o.put("gateway", p.gateway);
                o.put("dns1", p.dns1);
                o.put("dns2", p.dns2);
                arr.put(o);
            }
        } catch (Exception ignored) {
        }
        prefs.edit().putString(KEY_PROFILES, arr.toString()).apply();
    }
}
