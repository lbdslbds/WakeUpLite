"""Check a stock WakeUp APK against the rules for its manifest version, offline."""
import re
import struct
import sys
import zipfile
from pathlib import Path
from typing import NamedTuple

HOST = "com.suda.yzune.wakeupschedule"
APP = "L" + HOST.replace(".", "/") + "/"
TAB = APP + "tab/pages/main/"
PROFILE = APP + "profile/pages/main/"
UPDATE = APP + "launch/popup/HomeDialogHelper$initData$2$checkUpdateJob$1;"
OBJ = "Ljava/lang/Object;"
PROFILE_ROWS = {
    "ll_mine_tab_content_view_my_collection", "ll_mine_tab_content_view_vip",
    "ll_mine_tab_content_view_course", "ll_mine_tab_content_view_qr_scan",
    "ll_mine_tab_content_view_kf",
}
PROFILE_IDS = PROFILE_ROWS | {"mine_user_login_view", "ll_mine_vip_card"}


class Build(NamedTuple):
    code: int
    warmup: str
    router: str
    listener: str
    adapter: str
    failure: str


BUILDS = {
    "6.9.2": Build(582, "o0000O00", "Lo0OoOoO0/o0000O0;", "Lo0OOo0oO/o00000O;",
                   "Lo0O0OO0O/Oooo000;", "OoooOOo"),
    "7.0.0": Build(590, "o0000OoO", "Lo0o0OoO/o000OO;", "Lo0Ooo0oo/o00O000;",
                   "Lo0OOOOoO/oo000o;", "o000oOoO"),
}


def signatures(file, version):
    """Read the same independent method lists that the Java registration tests use."""
    result = {}
    for row in Path(__file__).with_name(file).read_text(encoding="ascii").splitlines():
        release, *_, kind, owner, method, signature = row.split()
        key = owner, method, signature
        if (release not in BUILDS and release != "*") or kind not in {"static", "instance"}:
            raise ValueError(row)
        if release in {"*", version}:
            if key in result:
                raise ValueError(row)
            result[key] = kind == "static"
    return result


def core(build):
    return {
        (APP + "launch/BaseApplication;", "onCreate", "()V"),
        (APP + "launch/BaseApplication;", "attachBaseContext", "(Landroid/content/Context;)V"),
        (TAB + "OooOo;", "<init>", "(Landroidx/fragment/app/FragmentManager;Ljava/util/List;)V"),
        (TAB + "o00Oo0;", "OooO0O0", "()Ljava/lang/String;"),
        (TAB + "ScheduleActivity;", build.warmup, "()V"),
        (TAB + "ScheduleActivity$preOptimizeLogin$1;", "invokeSuspend", f"({OBJ}){OBJ}"),
        (UPDATE, "invokeSuspend", f"({OBJ}){OBJ}"),
        (PROFILE + "ProfileMainFragment;", "onCreateView",
         "(Landroid/view/LayoutInflater;Landroid/view/ViewGroup;Landroid/os/Bundle;)Landroid/view/View;"),
        (PROFILE + "ProfileMainFragment;", "o00Oo0", "()Landroidx/compose/ui/platform/ComposeView;"),
        (build.router, "OooOO0O", "(Landroid/app/Activity;I)V"),
        (build.router, "OooOO0o", "(Landroidx/fragment/app/Fragment;I)V"),
    }


def manifest_version(xml):
    # Read the binary XML root attributes without installing the APK or relying on its filename.
    def word(off):
        return struct.unpack_from("<I", xml, off)[0]

    pool = 8
    start = pool + word(pool + 20)
    utf8 = word(pool + 16) & 0x100

    def string(index):
        pos = start + word(pool + 28 + 4 * index)
        if utf8:
            pos += 2 if xml[pos] & 0x80 else 1  # UTF-16 length
            pos += 2 if xml[pos] & 0x80 else 1  # UTF-8 length
            return xml[pos:xml.index(b"\0", pos)].decode()
        size = struct.unpack_from("<H", xml, pos)[0]
        return xml[pos + 2:pos + 2 + 2 * size].decode("utf-16le")

    offset = pool + word(pool + 4)
    while offset < len(xml):
        kind, header, size = struct.unpack_from("<HHI", xml, offset)
        if size < 8:
            raise ValueError("Invalid XML chunk")
        if kind == 0x102:  # RES_XML_START_ELEMENT_TYPE
            root = offset + header
            if string(word(root + 4)) != "manifest":
                break
            first, stride, count = struct.unpack_from("<HHH", xml, root + 8)
            attrs = {}
            for i in range(count):
                pos = root + first + i * stride
                value = word(pos + 16)
                attrs[string(word(pos + 4))] = string(value) if xml[pos + 15] == 3 else value
            name = attrs.get("versionName")
            code = (attrs.get("versionCodeMajor", 0) << 32) | attrs.get("versionCode", 0)
            if attrs.get("package") != HOST or name not in BUILDS or BUILDS[name].code != code:
                raise ValueError(f"Unsupported APK: {attrs.get('package')} {name} ({code})")
            return name
        offset += size
    raise ValueError("Missing manifest element")


def declared(dex, owners, callbacks, static_checks, parents):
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

    for i in range(word(96)):
        header = word(100) + i * 32
        owner = typ(word(header))
        parent = word(header + 8)
        if parent != 0xffffffff:
            parents[owner] = typ(parent)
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
                if not code and key not in callbacks:
                    continue
                if key in static_checks and bool(flags & 8) != static_checks[key]:
                    raise ValueError(f"Static/instance mismatch: {key}")
                yield key


def main():
    if len(sys.argv) != 2:
        raise SystemExit("python tests/verify_apk.py WakeUp-7.0.0.apk")
    with zipfile.ZipFile(sys.argv[1]) as apk:
        try:
            version = manifest_version(apk.read("AndroidManifest.xml"))
        except ValueError as error:
            raise SystemExit(str(error)) from error
        build = BUILDS[version]
        splash = signatures("splash.txt", version)
        telemetry = signatures("telemetry.txt", version)
        callbacks = {(build.listener, "OooO0OO", "()V"),
                     ("Lcom/homework/fastad/util/OooO00o;", "fail", "(ILjava/lang/String;)V")}
        failure = (build.adapter, build.failure, "(ILjava/lang/String;)V")
        static_checks = splash | telemetry | dict.fromkeys(callbacks | {failure}, False)
        expected = core(build) | set(static_checks)
        owners = {owner for owner, _, _ in expected}
        missing, parents = expected.copy(), {}
        for name in apk.namelist():
            if re.fullmatch(r"classes\d*\.dex", name):
                missing.difference_update(declared(apk.read(name), owners, callbacks, static_checks, parents))
        if missing:
            raise SystemExit(f"Unmatched signatures: {sorted(missing)}")
        for owner, _, _ in splash:
            if owner.endswith("SplashAdapter;"):
                parent, seen = parents.get(owner), {owner}
                while parent and parent != build.adapter and parent not in seen:
                    seen.add(parent)
                    parent = parents.get(parent)
                if parent != build.adapter:
                    raise SystemExit(f"Unexpected splash adapter superclass: {owner}")
        resources = apk.read("resources.arsc")
        for name in PROFILE_IDS | {"ll_mine_tab_content_view_new_help_feedback"}:
            if name.encode() not in resources and name.encode("utf-16le") not in resources:
                raise SystemExit(f"Missing profile resource: {name}")
        print(f"PASS - WakeUp {version} ({build.code}), {len(expected)} methods, "
              f"{len(splash)} splash and {len(telemetry)} telemetry targets, profile resources")


if __name__ == "__main__":
    main()
