# EthIP (`com.rilo.ethip`)

Aplikasi Android ringan (pure Android SDK, tanpa dependency eksternal) untuk mengatur **Static IP** dan **DHCP** khusus interface **Ethernet** secara resmi melalui Binder API `IEthernetManager` (membutuhkan akses root).

## Kenapa Dibuat?

Banyak ROM Android / tablet (seperti ColorOS / Android 17) tidak menyediakan menu ganti IP Ethernet di Settings, sementara Wi-Fi sudah punya. Aplikasi pihak ketiga lama biasanya hanya memodifikasi jaringan lewat `ip addr`, `ip route ... table 100`, `ip rule`, atau `ndc resolver` / `setprop net.dns1` yang sudah tidak berlaku di Android modern. Akibatnya:

- DNS static tidak pernah masuk ke `DnsResolver` Android (gagal resolve domain).
- `EthernetService` tetap mengira interface berjalan di mode DHCP sehingga rawan reset atau muncul IP ganda.
- Status Ethernet gagal lolos validasi (`IS_VALIDATED`).

**EthIP** langsung memanggil Binder API resmi Android `IEthernetManager.setConfiguration` (`service call ethernet 3`) sehingga:

- Konfigurasi tersimpan permanen di `ipconfig.txt` milik Android (`EthernetService`).
- DNS otomatis terdaftar di `DnsResolver`.
- `NetworkMonitor` memvalidasi koneksi internet (`IS_VALIDATED`).
- Sisa aturan manual lama (`ip rule pref 1000/1001` & `table 100`) otomatis dibersihkan.

## Fitur Utama

- **Static IP & DHCP Resmi**: ubah IPv4, Prefix (`/24` dengan preview subnet mask otomatis), Gateway, DNS 1, dan DNS 2 (opsional), atau kembali ke DHCP.
- **Status Ethernet Live**: badge status (`Terhubung · Tervalidasi`, `Terhubung · Tanpa Internet`, atau `Kabel Terputus`), IP aktif, gateway, DNS, mode, kecepatan link, dan MAC address.
- **Preset DNS Cepat**: Google (`8.8.8.8` / `8.8.4.4`), Cloudflare (`1.1.1.1` / `1.0.0.1`), AdGuard (`94.140.14.14` / `94.140.15.15`), dan Quad9 (`9.9.9.9` / `149.112.112.112`).
- **Profil Tersimpan**: simpan dan muat cepat konfigurasi jaringan (misalnya Kantor, Rumah, Lab).
- **Tes Koneksi**: ping langsung ke Gateway, `8.8.8.8`, dan `google.com` beserta latensinya.
- **Multi-interface & Tablet-friendly**: mendukung pemilihan interface (`eth0`, `usb0`, dll.), Light/Dark mode, dan layout edge-to-edge yang nyaman di layar tablet.

## Persyaratan

- Android 10+ (`minSdk 29`, `targetSdk 35`)
- Akses **root** (KernelSU / SukiSU / Magisk)

## Cara Instalasi & Pemakaian

1. Unduh APK dari halaman [Releases](../../releases).
2. Pasang APK di perangkat Android Anda.
3. Buka **KernelSU / SukiSU / Magisk Manager** dan izinkan akses **root** untuk **EthIP**.
4. Buka **EthIP**, lalu tekan tombol **Segarkan**.
5. Pilih mode **Static IP** atau **DHCP**, isi pengaturan (atau pilih preset DNS / profil tersimpan), lalu tekan **Terapkan**.

## Build dari Source

Siapkan JDK 17/21 dan Android SDK (`platforms/android-35` & `build-tools/35.0.0`), lalu atur `sdk.dir` di `local.properties` dan jalankan:

```bash
gradle assembleDebug
```

Hasil build akan berada di `app/build/outputs/apk/debug/app-debug.apk`.
