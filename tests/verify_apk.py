"""Check all target methods in an unmodified WakeUp 6.9.2 APK offline."""
import re
import struct
import sys
import zipfile
from pathlib import Path

APP = "Lcom/suda/yzune/wakeupschedule/"
TAB = APP + "tab/pages/main/"
PROFILE = APP + "profile/pages/main/"
UPDATE = APP + "launch/popup/HomeDialogHelper$initData$2$checkUpdateJob$1;"
ROUTER = "Lo0OoOoO0/o0000O0;"
OBJ = "Ljava/lang/Object;"

EXPECTED = {
    (APP + "launch/BaseApplication;", "onCreate", "()V"),
    (APP + "launch/BaseApplication;", "attachBaseContext", "(Landroid/content/Context;)V"),
    (TAB + "OooOo;", "<init>", "(Landroidx/fragment/app/FragmentManager;Ljava/util/List;)V"),
    (TAB + "o00Oo0;", "OooO0O0", "()Ljava/lang/String;"),
    (TAB + "ScheduleActivity;", "o0000O00", "()V"),
    (TAB + "ScheduleActivity$preOptimizeLogin$1;", "invokeSuspend", f"({OBJ}){OBJ}"),
    (UPDATE, "invokeSuspend", f"({OBJ}){OBJ}"),
    (PROFILE + "ProfileMainFragment;", "onCreateView",
     "(Landroid/view/LayoutInflater;Landroid/view/ViewGroup;Landroid/os/Bundle;)Landroid/view/View;"),
    (PROFILE + "ProfileMainFragment;", "o00Oo0", "()Landroidx/compose/ui/platform/ComposeView;"),
    (ROUTER, "OooOO0O", "(Landroid/app/Activity;I)V"),
    (ROUTER, "OooOO0o", "(Landroidx/fragment/app/Fragment;I)V"),
}

MANAGERS = {
    "baidu/FastAdBDManager": "initBaiduSDK",
    "csj/FastAdCsjManager": "initCsjSDK",
    "hc/FastAdHcManager": "initHcSDK",
    "ks/FastAdKsManager": "initKsSdk",
    "ylh/FastAdYlhManager": "initYlhSDK",
    "youku/FastAdYkManager": "initYoukuSDK",
}
ADAPTERS = {
    "api/ApiSplashAdapter", "baidu/BDSplashAdapter", "baidu/BDHalfSplashAdapter",
    "csj/CsjSplashAdapter", "csj/CsjHalfSplashAdapter", "hc/HcSplashAdapter",
    "ks/KsSplashAdapter", "ks/KsHalfSplashAdapter", "ylh/YlhSplashAdapter",
    "ylh/YlhHalfSplashAdapter", "youku/YkSplashAdapter",
}
FAST = "Lcom/homework/fastad/"
BOOST = FAST + "splash/tool/SplashBoostUtil;"
GATES = "Lo0OOo0oO/o000000O;"
BRIDGE = "Lo0OOo0o/o000oOoO;"
LISTENER = "Lo0OOo0oO/o00000O;"
INIT = FAST + "util/OooO00o;"
REQUEST = "(Landroid/app/Activity;Landroidx/lifecycle/Lifecycle;" + LISTENER + ")V"
STATIC_ADS = {
    (GATES, "OooO0Oo", "()Z"), (GATES, "OooO00o", "()Z"),
    (BRIDGE, "OooO0Oo", REQUEST), (BRIDGE, "OooO0OO", REQUEST),
    (BRIDGE, "OooO0o0", "(Landroid/app/Application;Ljava/lang/String;ZLjava/lang/String;Ljava/lang/String;)V"),
    (BOOST, "OooO00o", "(Ljava/lang/String;Z)V"),
    (BOOST, "OooO0Oo", "(" + FAST + "strategy/OooOO0O;)V"),
} | {("Lcom/fastad/" + cls + ";", name, "(" + INIT + ")V") for cls, name in MANAGERS.items()}
INSTANCE_ADS = {
    (FAST + "init/FastAdPreferencePreloadProvider;", "onCreate", "()Z"),
    ("Lcom/byazt/om/MainServerManager;", "onCreate", "()Z"),
    ("Lcom/kwad/sdk/api/proxy/app/AdSdkFileProvider;", "onCreate", "()Z"),
    ("Lo0O00o0O/OooO0o;", "OooOOo", "()V"),
    (FAST + "strategy/FastAdStrategyConfig;", "OooOoO0", "()V"),
    (FAST + "strategy/OooOOO0;", "OooO0o", "(" + FAST + "model/CodePos;)V"),
} | {("Lcom/fastad/" + cls + ";", "OooOooo", "()V") for cls in ADAPTERS}
INTERFACE_CALLBACKS = {(LISTENER, "OooO0OO", "()V"), (INIT, "fail", "(ILjava/lang/String;)V")}
EXPECTED |= STATIC_ADS | INSTANCE_ADS | INTERFACE_CALLBACKS
EXPECTED.add(("Lo0O0OO0O/Oooo000;", "OoooOOo", "(ILjava/lang/String;)V"))

# Independent signatures from the original APK, also compared with the Java registration plan.
TELEMETRY = {}
for row in Path(__file__).with_name("telemetry.txt").read_text(encoding="ascii").splitlines():
    kind, owner, method, signature = row.split()
    key = owner, method, signature
    if kind not in {"static", "instance"} or key in TELEMETRY:
        raise ValueError(row)
    TELEMETRY[key] = kind == "static"
EXPECTED.update(TELEMETRY)
STATIC_CHECKS = {key: key in STATIC_ADS for key in STATIC_ADS | INSTANCE_ADS} | TELEMETRY


def declared(dex):
    def word(off):
        return struct.unpack_from("<I", dex, off)[0]

    def short(off):
        return struct.unpack_from("<H", dex, off)[0]

    def leb(pos):
        value = 0
        for shift in range(0, 35, 7):
            b = dex[pos]
            pos += 1
            value |= (b & 127) << shift
            if b < 128:
                return value, pos
        raise ValueError("invalid ULEB128")

    def string(index):
        _, start = leb(word(word(60) + 4 * index))
        return dex[start:dex.index(b"\0", start)].decode("utf-8", errors="replace")

    def typ(index):
        return string(word(word(68) + 4 * index))

    owners = {method[0] for method in EXPECTED}
    for i in range(word(96)):
        header = word(100) + i * 32
        owner = typ(word(header))
        pos = word(header + 24)
        if owner not in owners or not pos:
            continue
        counts = []
        for _ in range(4):
            value, pos = leb(pos)
            counts.append(value)
        for _ in range(2 * (counts[0] + counts[1])):
            _, pos = leb(pos)
        for count in counts[2:]:
            mid = 0
            for _ in range(count):
                delta, pos = leb(pos)
                mid += delta
                flags, pos = leb(pos)
                code, pos = leb(pos)
                method = word(92) + mid * 8
                proto = word(76) + short(method + 2) * 12
                params = word(proto + 8)
                args = "".join(typ(short(params + 4 + 2 * j))
                               for j in range(word(params) if params else 0))
                key = owner, string(word(method + 4)), "(" + args + ")" + typ(word(proto + 4))
                if not code and key not in INTERFACE_CALLBACKS:
                    continue
                if key in STATIC_CHECKS and bool(flags & 8) != STATIC_CHECKS[key]:
                    raise ValueError(f"Static/instance mismatch: {key}")
                yield key


def main():
    if len(sys.argv) != 2:
        raise SystemExit("python verify_apk.py WakeUp-6.9.2.apk")
    with zipfile.ZipFile(sys.argv[1]) as apk:
        missing = EXPECTED.copy()
        for name in apk.namelist():
            if re.fullmatch(r"classes\d*\.dex", name):
                missing.difference_update(declared(apk.read(name)))
        if missing:
            raise SystemExit(f"Unmatched signatures: {sorted(missing)}")
        print(f"PASS - {len(EXPECTED)} methods, including {len(STATIC_ADS | INSTANCE_ADS)} splash "
              f"and {len(TELEMETRY)} telemetry targets")


if __name__ == "__main__":
    main()
