package com.rilo.ethip;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class EthernetController {

    private static final Pattern IFACE_NAME_PATTERN = Pattern.compile("^[a-zA-Z0-9_.-]+$");
    private static final Pattern LINK_IFACE_PATTERN = Pattern.compile("^\\d+:\\s+((?:eth|usb)\\d+)(?:@[^:]*)?:", Pattern.MULTILINE);
    private static final Pattern IP4_CIDR_PATTERN = Pattern.compile("inet\\s+(\\d+\\.\\d+\\.\\d+\\.\\d+)/(\\d+)");
    private static final Pattern DEFAULT_GW_PATTERN = Pattern.compile("default\\s+via\\s+(\\d+\\.\\d+\\.\\d+\\.\\d+)");
    private static final Pattern LP_GW_PATTERN = Pattern.compile("0\\.0\\.0\\.0/0\\s*->\\s*(\\d+\\.\\d+\\.\\d+\\.\\d+)");
    private static final Pattern LP_DNS_PATTERN = Pattern.compile("DnsAddresses:\\s*\\[([^\\]]*)\\]");
    private static final Pattern IPV4_EXTRACT_PATTERN = Pattern.compile("\\b((?:\\d{1,3}\\.){3}\\d{1,3})\\b");
    private static final Pattern SAVED_STATIC_PATTERN = Pattern.compile(
            "IP address\\s+(\\d+\\.\\d+\\.\\d+\\.\\d+)/(\\d+)\\s+Gateway\\s+(\\d+\\.\\d+\\.\\d+\\.\\d+)\\s+DNS servers:\\s*\\[([^\\]]*)\\]");
    private static final Pattern PING_TIME_PATTERN = Pattern.compile("time=([0-9.]+)\\s*ms");
    private static final Pattern PARCEL_OK_PATTERN = Pattern.compile("Parcel\\(\\s*00000000");

    public static final class ExecResult {
        public final int exitCode;
        public final String stdout;
        public final String stderr;
        public final boolean timedOut;

        ExecResult(int exitCode, String stdout, String stderr, boolean timedOut) {
            this.exitCode = exitCode;
            this.stdout = stdout != null ? stdout : "";
            this.stderr = stderr != null ? stderr : "";
            this.timedOut = timedOut;
        }

        public boolean isOk() {
            return !timedOut && exitCode == 0;
        }
    }

    public static final class EthernetStatus {
        public boolean rootGranted;
        public String error;
        public List<String> interfaces = new ArrayList<>();
        public String iface = "eth0";
        public boolean linkUp;
        public String speedMbps = "";
        public String mac = "";
        public String assignment = "UNASSIGNED";
        public String activeIp = "";
        public int prefixLength = 24;
        public String gateway = "";
        public List<String> dnsServers = new ArrayList<>();
        public boolean validated;
        public String savedIp = "";
        public int savedPrefix = 24;
        public String savedGateway = "";
        public List<String> savedDns = new ArrayList<>();
    }

    public static final class ApplyResult {
        public final boolean success;
        public final String message;
        public final String rawOutput;

        ApplyResult(boolean success, String message, String rawOutput) {
            this.success = success;
            this.message = message;
            this.rawOutput = rawOutput != null ? rawOutput : "";
        }
    }

    public static final class PingItem {
        public final String label;
        public final String target;
        public final boolean ok;
        public final String detail;

        PingItem(String label, String target, boolean ok, String detail) {
            this.label = label;
            this.target = target;
            this.ok = ok;
            this.detail = detail;
        }
    }

    public static final class PingTestResult {
        public final boolean rootGranted;
        public final List<PingItem> items = new ArrayList<>();

        PingTestResult(boolean rootGranted) {
            this.rootGranted = rootGranted;
        }
    }

    public ExecResult runRoot(String script) {
        return runRoot(script, 12);
    }

    public ExecResult runRoot(String script, int timeoutSec) {
        Process process = null;
        try {
            process = new ProcessBuilder("su", "-c", "sh").start();

            BufferedWriter writer = new BufferedWriter(
                    new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
            writer.write(script);
            writer.write("\nexit\n");
            writer.flush();
            writer.close();

            StreamGobbler outGobbler = new StreamGobbler(process.getInputStream());
            StreamGobbler errGobbler = new StreamGobbler(process.getErrorStream());
            Thread outThread = new Thread(outGobbler, "su-stdout");
            Thread errThread = new Thread(errGobbler, "su-stderr");
            outThread.start();
            errThread.start();

            boolean finished = process.waitFor(timeoutSec, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                outThread.join(500);
                errThread.join(500);
                return new ExecResult(-1, outGobbler.getText(), "Timeout menjalankan perintah root", true);
            }

            outThread.join(1000);
            errThread.join(1000);
            return new ExecResult(process.exitValue(), outGobbler.getText(), errGobbler.getText(), false);
        } catch (Exception e) {
            if (process != null) {
                process.destroyForcibly();
            }
            return new ExecResult(-1, "", e.getMessage() != null ? e.getMessage() : e.toString(), false);
        }
    }

    public boolean hasRootAccess() {
        ExecResult res = runRoot("id", 6);
        return res.isOk() && res.stdout.contains("uid=0");
    }

    public EthernetStatus readStatus(String preferredIface) {
        EthernetStatus status = new EthernetStatus();
        String safeIface = sanitizeIface(preferredIface);

        String script = ""
                + "echo '===ID==='\n"
                + "id\n"
                + "echo '===LINKS==='\n"
                + "ip -o link show 2>/dev/null\n"
                + "echo '===ETHERNET==='\n"
                + "dumpsys ethernet 2>/dev/null\n"
                + "echo '===CONN==='\n"
                + "dumpsys connectivity 2>/dev/null | grep -E 'NetworkAgentInfo.*(ETHERNET|Ethernet)' | head -n 4\n"
                + "echo '===IFACE_PLACEHOLDER==='\n"
                + "IF='" + safeIface + "'\n"
                + "if [ ! -d \"/sys/class/net/$IF\" ]; then\n"
                + "  FOUND=$(ip -o link show 2>/dev/null | sed -n 's/^[0-9]*: \\(\\(eth\\|usb\\)[0-9]*\\).*/\\1/p' | head -n 1)\n"
                + "  if [ -n \"$FOUND\" ]; then IF=\"$FOUND\"; fi\n"
                + "fi\n"
                + "echo \"SELECTED_IF=$IF\"\n"
                + "echo '===SYSFS==='\n"
                + "echo \"operstate=$(cat /sys/class/net/$IF/operstate 2>/dev/null)\"\n"
                + "echo \"carrier=$(cat /sys/class/net/$IF/carrier 2>/dev/null)\"\n"
                + "echo \"speed=$(cat /sys/class/net/$IF/speed 2>/dev/null)\"\n"
                + "echo \"mac=$(cat /sys/class/net/$IF/address 2>/dev/null)\"\n"
                + "echo '===IP4==='\n"
                + "ip -4 addr show \"$IF\" 2>/dev/null\n"
                + "echo '===ROUTE==='\n"
                + "ip route show table \"$IF\" 2>/dev/null\n"
                + "echo '---MAIN---'\n"
                + "ip route show dev \"$IF\" 2>/dev/null\n";

        ExecResult res = runRoot(script, 12);
        if (!res.stdout.contains("uid=0")) {
            status.rootGranted = false;
            status.error = res.timedOut
                    ? "Permintaan akses root timeout."
                    : (res.stderr.isEmpty() ? "Akses root tidak diizinkan." : res.stderr.trim());
            status.interfaces.add(safeIface);
            status.iface = safeIface;
            return status;
        }

        status.rootGranted = true;
        String linksSec = section(res.stdout, "===LINKS===", "===ETHERNET===");
        String ethSec = section(res.stdout, "===ETHERNET===", "===CONN===");
        String connSec = section(res.stdout, "===CONN===", "===IFACE_PLACEHOLDER===");
        String selSec = section(res.stdout, "===IFACE_PLACEHOLDER===", "===SYSFS===");
        String sysSec = section(res.stdout, "===SYSFS===", "===IP4===");
        String ip4Sec = section(res.stdout, "===IP4===", "===ROUTE===");
        String routeSec = sectionAfter(res.stdout, "===ROUTE===");

        Set<String> ifaceSet = new LinkedHashSet<>();
        Matcher lm = LINK_IFACE_PATTERN.matcher(linksSec);
        while (lm.find()) {
            ifaceSet.add(lm.group(1));
        }

        Matcher selMatcher = Pattern.compile("SELECTED_IF=([a-zA-Z0-9_.-]+)").matcher(selSec);
        if (selMatcher.find()) {
            status.iface = selMatcher.group(1);
            ifaceSet.add(status.iface);
        } else {
            status.iface = safeIface;
        }
        if (ifaceSet.isEmpty()) {
            ifaceSet.add("eth0");
        }
        status.interfaces.addAll(ifaceSet);
        Collections.sort(status.interfaces);

        String operstate = kvValue(sysSec, "operstate");
        String carrier = kvValue(sysSec, "carrier");
        String speed = kvValue(sysSec, "speed");
        String mac = kvValue(sysSec, "mac");

        status.linkUp = "up".equalsIgnoreCase(operstate) || "1".equals(carrier);
        if (!speed.isEmpty() && !speed.startsWith("-")) {
            status.speedMbps = speed + " Mbps";
        }
        status.mac = mac;

        Matcher ipm = IP4_CIDR_PATTERN.matcher(ip4Sec);
        if (ipm.find()) {
            status.activeIp = ipm.group(1);
            status.prefixLength = parseIntSafe(ipm.group(2), 24);
        }

        Matcher gwm = DEFAULT_GW_PATTERN.matcher(routeSec);
        if (gwm.find()) {
            status.gateway = gwm.group(1);
        }

        parseEthernetDump(ethSec, status);

        if (connSec.contains("IS_VALIDATED") || connSec.contains("&VALIDATED&") || connSec.contains("VALIDATED&")) {
            status.validated = true;
        }

        return status;
    }

    private void parseEthernetDump(String ethDump, EthernetStatus status) {
        String[] lines = ethDump.split("\\r?\\n");
        boolean inIpConfigs = false;
        boolean matchedIfaceConfig = false;
        String ifacePrefix = status.iface + ":";

        for (String rawLine : lines) {
            String trimmed = rawLine.trim();
            if (trimmed.startsWith("IP Configurations:")) {
                inIpConfigs = true;
                matchedIfaceConfig = false;
                continue;
            }
            if (inIpConfigs && (trimmed.startsWith("Network Capabilities:") || trimmed.startsWith("EthernetNetworkFactory"))) {
                inIpConfigs = false;
                matchedIfaceConfig = false;
                continue;
            }

            if (inIpConfigs) {
                if (trimmed.startsWith(ifacePrefix) && trimmed.contains("IP assignment:")) {
                    matchedIfaceConfig = true;
                    int idx = trimmed.indexOf("IP assignment:");
                    String mode = trimmed.substring(idx + "IP assignment:".length()).trim();
                    if (!mode.isEmpty()) {
                        status.assignment = mode.split("\\s+")[0].trim();
                    }
                    continue;
                } else if (trimmed.contains("IP assignment:") && !trimmed.startsWith(ifacePrefix)) {
                    matchedIfaceConfig = false;
                    continue;
                }

                if (matchedIfaceConfig && trimmed.startsWith("Static configuration:")) {
                    Matcher sm = SAVED_STATIC_PATTERN.matcher(trimmed);
                    if (sm.find()) {
                        status.savedIp = sm.group(1);
                        status.savedPrefix = parseIntSafe(sm.group(2), 24);
                        status.savedGateway = sm.group(3);
                        status.savedDns.addAll(extractIpv4List(sm.group(4)));
                    }
                }
            }

            if (trimmed.startsWith(status.iface + ":NetworkInterfaceState{")) {
                if (trimmed.contains("up: true")) {
                    status.linkUp = true;
                }
                Matcher dnsM = LP_DNS_PATTERN.matcher(trimmed);
                if (dnsM.find()) {
                    status.dnsServers.clear();
                    String dnsBlock = dnsM.group(1);
                    String[] parts = dnsBlock.split(",");
                    for (String p : parts) {
                        String clean = p.trim();
                        if (clean.startsWith("/")) {
                            clean = clean.substring(1);
                        }
                        if (!clean.isEmpty()) {
                            status.dnsServers.add(clean);
                        }
                    }
                }
                if (status.gateway.isEmpty()) {
                    Matcher lpGw = LP_GW_PATTERN.matcher(trimmed);
                    if (lpGw.find()) {
                        status.gateway = lpGw.group(1);
                    }
                }
            }
        }

        if ("UNASSIGNED".equals(status.assignment) && !status.activeIp.isEmpty()) {
            status.assignment = "DHCP";
        }
    }

    public ApplyResult applyStatic(String iface, String ip, int prefix, String gateway, String dns1, String dns2) {
        String safeIface = sanitizeIface(iface);
        if (!isValidIpv4(ip)) {
            return new ApplyResult(false, "Alamat IP tidak valid.", "");
        }
        if (prefix < 1 || prefix > 30) {
            return new ApplyResult(false, "Prefix harus antara 1 sampai 30.", "");
        }
        if (!isValidIpv4(gateway)) {
            return new ApplyResult(false, "Gateway tidak valid.", "");
        }
        if (!isValidIpv4(dns1)) {
            return new ApplyResult(false, "DNS 1 wajib diisi dengan IPv4 valid.", "");
        }
        boolean hasDns2 = dns2 != null && !dns2.trim().isEmpty();
        if (hasDns2 && !isValidIpv4(dns2.trim())) {
            return new ApplyResult(false, "DNS 2 tidak valid.", "");
        }

        long ipLe = ipv4ToLittleEndianUnsigned(ip.trim());
        long gwLe = ipv4ToLittleEndianUnsigned(gateway.trim());
        long dns1Le = ipv4ToLittleEndianUnsigned(dns1.trim());
        StringBuilder cmd = new StringBuilder();
        cmd.append("service call ethernet 3 ")
                .append("s16 ").append(safeIface).append(" ")
                .append("i32 1 ")
                .append("s16 STATIC ")
                .append("s16 NONE ")
                .append("s16 android.net.StaticIpConfiguration ")
                .append("s16 android.net.LinkAddress ")
                .append("i32 4 u32 ").append(ipLe).append(" ")
                .append("i32 ").append(prefix).append(" ")
                .append("i32 0 ")
                .append("i32 0 ")
                .append("u64 18446744073709551615 ")
                .append("u64 18446744073709551615 ")
                .append("i32 4 u32 ").append(gwLe).append(" ")
                .append("i32 ").append(hasDns2 ? 2 : 1).append(" ")
                .append("i32 4 u32 ").append(dns1Le).append(" ");
        if (hasDns2) {
            long dns2Le = ipv4ToLittleEndianUnsigned(dns2.trim());
            cmd.append("i32 4 u32 ").append(dns2Le).append(" ");
        }
        cmd.append("u32 4294967295 u32 4294967295");

        String script = ""
                + "id\n"
                + "echo '===CALL==='\n"
                + cmd + "\n"
                + "echo '===RC==='\n"
                + "echo $?\n";

        ExecResult res = runRoot(script, 12);
        if (!res.stdout.contains("uid=0")) {
            return new ApplyResult(false, "Akses root belum diizinkan. Aktifkan di KernelSU / SukiSU Manager.", res.stderr);
        }

        if (PARCEL_OK_PATTERN.matcher(res.stdout).find()) {
            cleanupLegacyTable100();
            return new ApplyResult(true,
                    "Static IP " + ip.trim() + "/" + prefix + " berhasil diterapkan ke " + safeIface + ".",
                    res.stdout);
        }

        String detail = res.stderr.isEmpty() ? res.stdout.trim() : res.stderr.trim();
        return new ApplyResult(false, "Gagal menerapkan Static IP lewat IEthernetManager.", detail);
    }

    public ApplyResult applyDhcp(String iface) {
        String safeIface = sanitizeIface(iface);
        String script = ""
                + "id\n"
                + "echo '===CALL==='\n"
                + "service call ethernet 3 s16 " + safeIface
                + " i32 1 s16 DHCP s16 NONE u32 4294967295 u32 4294967295\n"
                + "echo '===RC==='\n"
                + "echo $?\n";

        ExecResult res = runRoot(script, 12);
        if (!res.stdout.contains("uid=0")) {
            return new ApplyResult(false, "Akses root belum diizinkan. Aktifkan di KernelSU / SukiSU Manager.", res.stderr);
        }

        if (PARCEL_OK_PATTERN.matcher(res.stdout).find()) {
            cleanupLegacyTable100();
            return new ApplyResult(true, "Mode DHCP berhasil diterapkan ke " + safeIface + ".", res.stdout);
        }

        String detail = res.stderr.isEmpty() ? res.stdout.trim() : res.stderr.trim();
        return new ApplyResult(false, "Gagal menerapkan mode DHCP lewat IEthernetManager.", detail);
    }

    private void cleanupLegacyTable100() {
        String cleanup = ""
                + "ip rule del pref 1000 lookup 100 2>/dev/null || true\n"
                + "ip rule del pref 1001 lookup 100 2>/dev/null || true\n"
                + "ip route flush table 100 2>/dev/null || true\n";
        runRoot(cleanup, 6);
    }

    public PingTestResult testConnectivity(String gateway) {
        String gw = isValidIpv4(gateway) ? gateway.trim() : "192.168.1.1";
        String script = ""
                + "id\n"
                + "echo '===GW==='\n"
                + "ping -c 1 -W 2 " + gw + " 2>&1; echo \"RC=$?\"\n"
                + "echo '===IP==='\n"
                + "ping -c 1 -W 2 8.8.8.8 2>&1; echo \"RC=$?\"\n"
                + "echo '===DNS==='\n"
                + "ping -c 1 -W 2 google.com 2>&1; echo \"RC=$?\"\n";

        ExecResult res = runRoot(script, 14);
        if (!res.stdout.contains("uid=0")) {
            return new PingTestResult(false);
        }

        PingTestResult result = new PingTestResult(true);
        result.items.add(parsePing("Gateway", gw, section(res.stdout, "===GW===", "===IP===")));
        result.items.add(parsePing("Internet IP", "8.8.8.8", section(res.stdout, "===IP===", "===DNS===")));
        result.items.add(parsePing("DNS / Domain", "google.com", sectionAfter(res.stdout, "===DNS===")));
        return result;
    }

    private PingItem parsePing(String label, String target, String out) {
        boolean ok = out.contains("RC=0");
        Matcher tm = PING_TIME_PATTERN.matcher(out);
        if (ok && tm.find()) {
            return new PingItem(label, target, true, tm.group(1) + " ms");
        }
        if (ok) {
            return new PingItem(label, target, true, "OK");
        }
        if (out.toLowerCase().contains("unknown host") || out.toLowerCase().contains("bad address")) {
            return new PingItem(label, target, false, "Gagal resolve DNS");
        }
        return new PingItem(label, target, false, "Timeout / gagal");
    }

    public static String sanitizeIface(String iface) {
        if (iface == null) {
            return "eth0";
        }
        String trimmed = iface.trim();
        if (IFACE_NAME_PATTERN.matcher(trimmed).matches()) {
            return trimmed;
        }
        return "eth0";
    }

    public static boolean isValidIpv4(String s) {
        if (s == null) {
            return false;
        }
        String trimmed = s.trim();
        String[] parts = trimmed.split("\\.", -1);
        if (parts.length != 4) {
            return false;
        }
        for (String part : parts) {
            if (part.isEmpty() || part.length() > 3) {
                return false;
            }
            for (int i = 0; i < part.length(); i++) {
                char c = part.charAt(i);
                if (c < '0' || c > '9') {
                    return false;
                }
            }
            int v = Integer.parseInt(part);
            if (v < 0 || v > 255) {
                return false;
            }
        }
        return true;
    }

    public static long ipv4ToLittleEndianUnsigned(String ip) {
        String[] parts = ip.trim().split("\\.");
        long o0 = Long.parseLong(parts[0]);
        long o1 = Long.parseLong(parts[1]);
        long o2 = Long.parseLong(parts[2]);
        long o3 = Long.parseLong(parts[3]);
        return (o3 << 24) | (o2 << 16) | (o1 << 8) | o0;
    }

    public static String prefixToSubnetMask(int prefix) {
        if (prefix < 0 || prefix > 32) {
            return "-";
        }
        long mask = prefix == 0 ? 0L : (0xFFFFFFFFL << (32 - prefix)) & 0xFFFFFFFFL;
        return ((mask >> 24) & 0xFF) + "."
                + ((mask >> 16) & 0xFF) + "."
                + ((mask >> 8) & 0xFF) + "."
                + (mask & 0xFF);
    }

    private static List<String> extractIpv4List(String text) {
        List<String> list = new ArrayList<>();
        Matcher m = IPV4_EXTRACT_PATTERN.matcher(text);
        while (m.find()) {
            String candidate = m.group(1);
            if (isValidIpv4(candidate)) {
                list.add(candidate);
            }
        }
        return list;
    }

    private static String section(String full, String startMarker, String endMarker) {
        int s = full.indexOf(startMarker);
        if (s < 0) {
            return "";
        }
        s += startMarker.length();
        int e = full.indexOf(endMarker, s);
        if (e < 0) {
            return full.substring(s);
        }
        return full.substring(s, e);
    }

    private static String sectionAfter(String full, String startMarker) {
        int s = full.indexOf(startMarker);
        if (s < 0) {
            return "";
        }
        return full.substring(s + startMarker.length());
    }

    private static String kvValue(String block, String key) {
        String prefix = key + "=";
        for (String line : block.split("\\r?\\n")) {
            String t = line.trim();
            if (t.startsWith(prefix)) {
                return t.substring(prefix.length()).trim();
            }
        }
        return "";
    }

    private static int parseIntSafe(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static final class StreamGobbler implements Runnable {
        private final InputStream stream;
        private final StringBuilder sb = new StringBuilder();

        StreamGobbler(InputStream stream) {
            this.stream = stream;
        }

        @Override
        public void run() {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            } catch (Exception ignored) {
            }
        }

        String getText() {
            return sb.toString();
        }
    }
}
