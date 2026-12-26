"""Check the WakeUp build's tab, login, profile and update method signatures offline."""
import struct
import sys
import zipfile

APP = "Lcom/suda/yzune/wakeupschedule/"
TAB = APP + "tab/pages/main/"
PROFILE = APP + "profile/pages/main/"
UPDATE = APP + "launch/popup/HomeDialogHelper$initData$2$checkUpdateJob$1;"
ROUTER = "Lo0OoOoO0/o0000O0;"
OBJ = "Ljava/lang/Object;"

EXPECTED = {
    (APP + "launch/BaseApplication;", "onCreate", "()V"),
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
                _, pos = leb(pos)
                code, pos = leb(pos)
                if not code:
                    continue
                method = word(92) + mid * 8
                proto = word(76) + short(method + 2) * 12
                params = word(proto + 8)
                args = "".join(typ(short(params + 4 + 2 * j))
                               for j in range(word(params) if params else 0))
                yield owner, string(word(method + 4)), "(" + args + ")" + typ(word(proto + 4))


def main():
    if len(sys.argv) != 2:
        raise SystemExit("python verify_apk.py WakeUp-6.9.2.apk")
    with zipfile.ZipFile(sys.argv[1]) as apk:
        dex = apk.read("classes6.dex")
        missing = EXPECTED.difference(declared(dex))
        if missing:
            raise SystemExit(f"Unmatched signatures: {sorted(missing)}")
        print(f"PASS - {len(EXPECTED)} method definitions in classes6.dex")


if __name__ == "__main__":
    main()
