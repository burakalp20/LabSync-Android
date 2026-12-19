"""Android Studio'nun Kotlin ve ZXing dosyalarıyla masaüstü bütünleşme testleri."""
import json
import os
from pathlib import Path
import re
import sqlite3
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[1]
STUDIO = Path(os.environ.get("STUDIO_HOME", "C:/Program Files/Android/Android Studio"))
JAVA = STUDIO / "jbr/bin/java.exe"
KOTLIN = STUDIO / "plugins/Kotlin/kotlinc"
MOBILE = ROOT / "app/src/main/java/lab/mobile"


# Yarım kalan yazımdan sonra SQLite verisinin önceki haliyle açıldığını kontrol eder.
def check_sqlite(directory):
    database = directory / "test.sqlite"
    before = directory / "before.json"
    after = directory / "after.json"
    source = (MOBILE / "Store.kt").read_text(encoding="utf-8")
    candidate = json.loads(after.read_text(encoding="utf-8"))
    assert candidate["counter"] == candidate["clock"] == 3
    assert candidate["pending"][0]["islem_id"] == "T2-3"
    schema = re.search(r'CREATE TABLE tablet [^"]+', source).group()
    connection = sqlite3.connect(database)
    try:
        connection.execute(schema)
        connection.execute("INSERT INTO tablet VALUES(1, ?)", (before.read_text(encoding="utf-8"),))
        connection.commit()
    finally:
        connection.close()

    # Yazım tamamlandıktan sonra, COMMIT öncesinde alt süreç kapanır.
    child = """
import os
from pathlib import Path
import sqlite3
import sys
connection = sqlite3.connect(sys.argv[1])
connection.execute("BEGIN IMMEDIATE")
state = Path(sys.argv[2]).read_text(encoding="utf-8")
connection.execute("REPLACE INTO tablet VALUES(1, ?)", (state,))
assert connection.execute("SELECT durum FROM tablet WHERE id=1").fetchone()[0] == state
os._exit(33)
"""
    result = subprocess.run([sys.executable, "-c", child, database, after], timeout=15)
    assert result.returncode == 33
    connection = sqlite3.connect(database)
    try:
        state = json.loads(connection.execute("SELECT durum FROM tablet WHERE id=1").fetchone()[0])
        assert state == json.loads(before.read_text(encoding="utf-8"))
        assert state["counter"] == state["clock"] == 2
        assert len(state["pending"]) == 1 and len(state["known"]) == 2
        assert connection.execute("PRAGMA integrity_check").fetchone()[0] == "ok"
    finally:
        connection.close()
    print("SQLite rollback and state recovery: OK")


# Android istemcisinin ağ kodunu masaüstünde derler ve yerel sunucuyla sınar.
def check_client(directory):
    zxing = STUDIO / "plugins/android/lib/core-3.5.0.jar"
    if not zxing.exists():
        zxing = next((Path.home() / ".gradle/caches/modules-2/files-2.1/com.google.zxing/core/3.5.0")
                     .glob("*/core-3.5.0.jar"))
    client = directory / "client.jar"
    jars = os.pathsep.join(["build/ekipman.jar", "build/gson.jar", str(zxing)])
    subprocess.run([JAVA, "-cp", str(KOTLIN / "lib/*"), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                    "-kotlin-home", KOTLIN, "-classpath", jars, MOBILE / "Api.kt",
                    "-d", client], cwd=ROOT, check=True, timeout=120)
    server = subprocess.Popen([JAVA, "-cp", jars, "lab.MainKt", "--sunucu",
                               "testler/baslangic.json", "0"], cwd=ROOT, stdout=subprocess.PIPE)
    try:
        port = re.search(rb"port (\d+)", server.stdout.readline()).group(1).decode()
        subprocess.run([JAVA, "-cp", jars + os.pathsep + str(client), "testler/OfflineCheck.java",
                        "http://127.0.0.1:" + port, directory / "before.json", directory / "after.json"],
                       cwd=ROOT, check=True, timeout=60)
    finally:
        server.terminate()
        server.wait(timeout=10)


if __name__ == "__main__":
    with tempfile.TemporaryDirectory(dir=str(ROOT / "build")) as temp:
        check_client(Path(temp))
        check_sqlite(Path(temp))
