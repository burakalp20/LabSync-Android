"""Yerel HTTP sunucusunda başlangıç, çakışma ve yanıt kaybından sonra tekrarı denetler."""
import json
import os
import re
import subprocess
from pathlib import Path
from urllib.request import Request, urlopen
from urllib.error import HTTPError

root = Path(__file__).resolve().parents[1]
studio = Path(os.environ.get("STUDIO_HOME", "C:/Program Files/Android/Android Studio"))
jbr = studio / "jbr/bin/java.exe"
java = str(jbr) if jbr.exists() else "java"
classpath = os.pathsep.join(str(root / "build" / f) for f in ("ekipman.jar", "gson.jar"))
with subprocess.Popen([java, "-cp", classpath, "lab.MainKt", "--sunucu",
                       str(root / "testler/baslangic.json"), "0"], stdout=subprocess.PIPE) as server:
    try:
        port = re.search(rb"port (\d+)", server.stdout.readline()).group(1).decode()
        base = "http://127.0.0.1:" + port
        with urlopen(base + "/baslangic", timeout=5) as response:
            assert len(json.load(response)["cihazlar"]) == 3

        def post(batch):
            request = Request(base + "/senkron", data=json.dumps(batch).encode(),
                              headers={"Content-Type": "application/json"})
            with urlopen(request, timeout=5) as response:
                return json.load(response)

        def send(device, user):
            return post([{"islem_id": device + "-1", "cihaz": device, "saat": 1,
                          "tur": "ODUNC", "ekipman": "E1", "kullanici": user, "adet": 0}])

        valid = {"cihaz": "T3", "islem_id": "T3-1", "tur": "TUKET", "malzeme": "M1", "adet": 1, "saat": 1}
        try:
            post([valid, dict(valid, islem_id="T3-2", saat=2, adet=-1)])
            raise AssertionError("Geçersiz paket kabul edildi")
        except HTTPError as error:
            assert error.code == 400
        assert post([])["log"] == []
        assert send("T2", "u2")["results"][0]["durum"] == "KABUL"
        conflict = send("T1", "u1")
        assert conflict["changed"][0]["islem_id"] == "T2-1"
        assert conflict["changed"][0]["kod"] == "ZATEN_ODUNCTE"
        assert conflict["reverted"] == conflict["changed"]
        duplicate = send("T1", "u1")
        assert duplicate["reverted"] == []
        assert (duplicate["added"], duplicate["duplicates"], len(duplicate["log"])) == (0, 1, 2)
        print("HTTP baslangic, senkron, cakisma ve tekrar: OK")
    finally:
        server.terminate()
