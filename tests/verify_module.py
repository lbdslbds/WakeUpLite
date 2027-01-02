"""Check the actual APK that will be loaded by libxposed, including its DEX class definitions."""
import re
import struct
import sys
import zipfile

from verify_apk import ADAPTER, FAILURE, HOST, LISTENER, PROFILE_IDS, ROUTER, VERSION_NAME, WARMUP, signatures

PREFIX = "META-INF/xposed/"
ENTRIES = {"lite": "Entry", "yuki": "YukiEntry_YukiHookXposedInit"}
API = b"Lio/github/libxposed/api/"
OBSOLETE = ("6.9.2", "本地夜间模式", "本地极简模式", "dev.local.wakeuplite.display",
            "Ldev/local/wakeuplite/LocalDisplay", "ks.FastAdKsManager", "splash.tool.SplashBoostUtil")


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
        resources = apk.read("resources.arsc")
        for text in OBSOLETE:
            assert text.encode() not in resources and text.encode("utf-16le") not in resources, text
        definitions = {}
        required = {
            VERSION_NAME, WARMUP, FAILURE,
            "精简模块已关闭 WakeUp 账号登录", "getIdentifier", *PROFILE_IDS,
            "getLongVersionCode", "Landroid/content/pm/PackageManager$PackageInfoFlags;",
            "attachBaseContext", "ScheduleActivity$preOptimizeLogin$1", "getEnclosingMethod",
            # WakeUp 7.0.0 membership unlock: predicate, cached identity and local login state.
            "o0ooO000.OooOo00", "o0o0OOo0.o0000O00",
            "com.suda.yzune.wakeupschedule.login.api.UserInfo", "vipStatus", "vipEndTime",
            "isPermanentVip", "vipType", "10001", "VIP会员", "OooO", "OooOO0",
            "o00oO0o", "o000OOo", "oo000o", "尊享权益", "setVisibility",
        }
        # The module checks the card but leaves the membership menu row alone.
        required.remove("ll_mine_tab_content_view_vip")
        for owner in (ROUTER, LISTENER, ADAPTER):
            required.add(owner[1:-1].replace("/", "."))
        for file in ("splash.txt", "telemetry.txt"):
            for owner, method, _ in signatures(file):
                # The SDK manager and adapter names share a prefix added at runtime.
                required.add(owner[1:-1].replace("/", ".").removeprefix("com.fastad."))
                required.add(method)
        for name in apk.namelist():
            if not re.fullmatch(r"classes\d*\.dex", name):
                continue
            dex = apk.read(name)
            assert b"Lde/robv/android/xposed/" not in dex, "legacy API reference"
            for text in OBSOLETE:
                assert text.encode() not in dex, ("obsolete code", text)
            required = {t for t in required if t.encode() not in dex}
            dex_classes = dict(classes(dex))
            if b"Ldev/local/wakeuplite/Rules;" in dex_classes:
                assert b"ll_mine_tab_content_view_new_help_feedback" not in dex, "keep the FAQ row"
                assert b"ll_mine_tab_content_view_vip" not in dex, "keep the membership row"
            definitions.update(dex_classes)
        assert not required, ("missing filters", sorted(required))
        assert b"Ldev/local/wakeuplite/Rules;" in definitions, "missing profile rules"
        assert b"Ldev/local/wakeuplite/SplashAds;" in definitions, "missing splash rule installer"
        assert b"Ldev/local/wakeuplite/Telemetry;" in definitions, "missing telemetry rule installer"
        assert b"Ldev/local/wakeuplite/VipUnlock;" in definitions, "missing local VIP state"
        assert not any(key.startswith(API) for key in definitions), "framework classes bundled"
        current = b"L" + entry.replace(".", "/").encode() + b";"
        seen = set()
        while current != API + b"XposedModule;":
            assert current in definitions and current not in seen, ("bad entry superclass", current)
            seen.add(current)
            current = definitions[current]
    print(f"PASS - {entry}, API 102, single scope, WakeUp {VERSION_NAME} only, profile, splash and telemetry, compile-only framework")


if __name__ == "__main__":
    verify(sys.argv[1], sys.argv[2])
