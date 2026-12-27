"""Check the actual APK that will be loaded by libxposed, including its DEX class definitions."""
import re
import struct
import sys
import zipfile

from verify_apk import ADAPTERS, MANAGERS, TELEMETRY

PREFIX = "META-INF/xposed/"
HOST = "com.suda.yzune.wakeupschedule"
ENTRIES = {"lite": "Entry", "yuki": "YukiEntry_YukiHookXposedInit"}
API = b"Lio/github/libxposed/api/"
PROFILE_ROWS = {
    "ll_mine_tab_content_view_my_collection": 0x7F09071B,
    "ll_mine_tab_content_view_vip": 0x7F09071F,
    "ll_mine_tab_content_view_course": 0x7F090717,
    "ll_mine_tab_content_view_qr_scan": 0x7F09071E,
    "ll_mine_tab_content_view_kf": 0x7F090719,
}


def classes(dex):
    def word(offset):
        return struct.unpack_from("<I", dex, offset)[0]

    def descriptor(index):
        string = word(word(68) + index * 4)
        pos = word(word(60) + string * 4)
        while dex[pos] & 128:  # skip the ULEB128 string length
            pos += 1
        return dex[pos + 1:dex.index(b"\0", pos + 1)]

    for i in range(word(96)):
        offset = word(100) + i * 32
        parent = word(offset + 8)
        yield descriptor(word(offset)), descriptor(parent) if parent != 0xffffffff else None


def verify(variant, path):
    entry = "dev.local.wakeuplite." + ENTRIES[variant]
    with zipfile.ZipFile(path) as apk:
        def metadata(name):
            assert apk.namelist().count(PREFIX + name) == 1, name
            return apk.read(PREFIX + name).decode().strip()

        assert apk.testzip() is None
        assert "assets/xposed_init" not in apk.namelist(), "legacy entry"
        assert metadata("java_init.list") == entry, "wrong entry"
        assert metadata("scope.list") == HOST, "unexpected scope"
        props = dict(line.split("=", 1) for line in metadata("module.prop").splitlines()
                     if line and not line.startswith("#"))
        assert props["minApiVersion"] == props["targetApiVersion"] == "102", props
        assert props["staticScope"] == "true" and props.get("autoHotReload", "false") == "false"
        definitions = {}
        required = {
            "getLongVersionCode", "Landroid/content/pm/PackageManager$PackageInfoFlags;",
            "attachBaseContext", "FastAdPreferencePreloadProvider",
            "MainServerManager", "AdSdkFileProvider", "FastAdStrategyConfig", "SplashBoostUtil",
            "o0OOo0oO.o000000O", "o0OOo0o.o000oOoO", "o0O00o0O.OooO0o", "OoooOOo",
            *MANAGERS.values(), *(cls.replace("/", ".") for cls in ADAPTERS | MANAGERS.keys()),
            *(owner[1:-1].replace("/", ".") for owner, _, _ in TELEMETRY),
            *(method for _, method, _ in TELEMETRY),
        }
        for name in apk.namelist():
            if not re.fullmatch(r"classes\d*\.dex", name):
                continue
            dex = apk.read(name)
            assert b"Lde/robv/android/xposed/" not in dex, "legacy API reference"
            required = {t for t in required if t.encode() not in dex}
            dex_classes = dict(classes(dex))
            if b"Ldev/local/wakeuplite/Rules;" in dex_classes:
                for row, resource_id in PROFILE_ROWS.items():
                    assert row.encode() in dex and struct.pack("<I", resource_id) in dex, row
                assert b"ll_mine_tab_content_view_new_help_feedback" not in dex, "keep the FAQ row"
            definitions.update(dex_classes)
        assert not required, ("missing filters", sorted(required))
        assert b"Ldev/local/wakeuplite/Rules;" in definitions, "missing profile rules"
        assert b"Ldev/local/wakeuplite/SplashAds;" in definitions, "missing splash rule installer"
        assert b"Ldev/local/wakeuplite/Telemetry;" in definitions, "missing telemetry rule installer"
        assert not any(key.startswith(API) for key in definitions), "framework classes bundled"
        current = b"L" + entry.replace(".", "/").encode() + b";"
        seen = set()
        while current != API + b"XposedModule;":
            assert current in definitions and current not in seen, ("bad entry superclass", current)
            seen.add(current)
            current = definitions[current]
    print(f"PASS - {entry}, API 102, single scope, 5 profile rows, splash SDKs, telemetry, compile-only framework")


if __name__ == "__main__":
    verify(sys.argv[1], sys.argv[2])
