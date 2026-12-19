"""Windows'ta proje sunucusunu ve seçili Android emülatörünü başlatır."""
import json
import os
from pathlib import Path
import subprocess
import time
from urllib.request import urlopen


ROOT = Path(__file__).resolve().parent
SDK = Path(os.environ.get("ANDROID_HOME") or Path.home() / "AppData/Local/Android/Sdk")
ADB = SDK / "platform-tools/adb.exe"
AVD = "Medium_Phone_API_37.0"


def adb(*args):
    return subprocess.check_output([str(ADB), *args], text=True, timeout=90).strip()


# Çalışan emülatörler arasından demo için seçilen cihazı bulur.
def find_device():
    for line in adb("devices").splitlines():
        if line.startswith("emulator-") and line.endswith("\tdevice"):
            serial = line.split()[0]
            if adb("-s", serial, "emu", "avd", "name").splitlines()[0] == AVD:
                return serial


# Emülatörü hazır hale getirir ve Android açılana kadar bekler.
def boot():
    serial = find_device()
    process = None
    if not serial and AVD not in subprocess.check_output(
        [str(SDK / "emulator/emulator.exe"), "-list-avds"], text=True
    ).splitlines():
        raise RuntimeError(f"{AVD} bulunamadı. Android Studio Device Manager'ı kontrol et.")
    if not serial and not any(line.startswith("emulator-") and line.endswith("\toffline")
                              for line in adb("devices").splitlines()):
        process = subprocess.Popen([str(SDK / "emulator/emulator.exe"), "-avd", AVD])
    for _ in range(120):
        serial = find_device()
        if serial and adb("-s", serial, "shell", "getprop", "sys.boot_completed") == "1":
            return serial
        if process and process.poll() not in (None, 0):
            raise RuntimeError("Emülatör başlatılamadı. Yukarıdaki hata mesajını kontrol et.")
        time.sleep(2)
    raise TimeoutError("Emülatör açılışı tamamlanamadı.")


# Sunucunun başlangıç verisi isteğine cevap verip vermediğini kontrol eder.
def server_ready():
    try:
        with urlopen("http://127.0.0.1:8080/baslangic", timeout=2) as response:
            return "cihazlar" in json.load(response)
    except OSError:
        return False


# Sunucuyu ve emülatörü hazırlayıp uygulamayı cihaza kurar.
def main():
    os.chdir(ROOT)
    apk = ROOT / "app/build/outputs/apk/debug/app-debug.apk"
    if not apk.exists():
        raise FileNotFoundError("APK bulunamadı. Önce gradlew.bat :app:assembleDebug çalıştır.")
    print("Emülatör bekleniyor...", flush=True)
    serial = boot()
    if not server_ready():
        subprocess.Popen(["cmd.exe", "/k", "calistir.bat", "--sunucu",
                          "testler\\baslangic.json", "8080"], creationflags=subprocess.CREATE_NEW_CONSOLE)
        for _ in range(30):
            if server_ready():
                break
            time.sleep(1)
        else:
            raise RuntimeError("Sunucu 8080 portunda yanıt vermedi.")
    result = adb("-s", serial, "install", "-r", str(apk))
    if "Success" not in result:
        raise RuntimeError(result)
    started = adb("-s", serial, "shell", "am", "start", "-W", "-n",
                  "dev.labsync.inventory/lab.mobile.MainActivity")
    if "Status: ok" not in started:
        raise RuntimeError(started)
    print(started)
    print("Sunucu adresi http://10.0.2.2:8080")


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print(exc)
        input("Kapatmak için Enter'a bas.")
        raise SystemExit(1)
