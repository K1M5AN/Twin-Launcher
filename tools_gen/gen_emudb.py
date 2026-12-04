"""Turn the emulator facts (package, activity, intent action / data / extras) from NeoStation's
system files into Twin Launcher's own Emu(...) entries. Only the launch facts are used."""
import json, glob, os, re, shlex, sys

src = sys.argv[1]          # .../assets/systems
out = sys.argv[2]          # EmuDb.kt

# NeoStation system id -> Twin system id
MAP = {
    "nes": "nes", "fc": "nes", "fds": "nes", "snes": "snes", "sfc": "snes",
    "gb": "gb", "gbc": "gbc", "gba": "gba", "ds": "nds", "3ds": "3ds", "n64": "n64",
    "gc": "gc", "wii": "wii", "switch": "switch",
    "ps1": "psx", "ps2": "ps2", "psp": "psp",
    "md": "md", "genesis": "md", "sms": "sms", "mark3": "sms", "gg": "gg", "32x": "32x",
    "scd": "segacd", "mcd": "segacd", "sat": "saturn", "dc": "dc",
    "arc": "arcade", "mame": "arcade", "fbneo": "arcade", "cps1": "arcade", "cps2": "arcade", "cps3": "arcade",
    "neogeo": "neogeo", "pce": "pce", "tg16": "pce", "pccd": "pcecd", "tgcd": "pcecd",
    "2600": "atari2600", "7800": "atari7800", "lynx": "lynx", "ngp": "ngp", "ngpc": "ngp",
    "ws": "ws", "wsc": "ws", "vb": "vb", "dos": "dos",
    "windows": "windows",
}
# Clearer names for a few entries
RENAME = {"Winlator Cmod (Old)": "Winlator"}
RA_ACT = "com.retroarch.browser.retroactivity.RetroActivityFuture"

def kstr(s): return '"' + s.replace('\\', '\\\\').replace('"', '\\"').replace('$', '\\$') + '"'

def placeholder(v):
    # NeoStation reads ROMs through Android's folder access (SAF), so its {file.uri} / {file.localuri}
    # are content:// links to the game, not file:// paths. In an extra Twin passes the same kind of
    # link ({saf}: the shared folder's link, or Twin's own one when no folder is shared).
    v = v.replace("{file.path}", "{path}").replace("{file.uri}", "{saf}").replace("{file.localuri}", "{saf}")
    return v

FLAGS = {"--activity-no-history": "Intent.FLAG_ACTIVITY_NO_HISTORY"}

per = {}
skipped = 0
for f in sorted(glob.glob(os.path.join(src, "*.json"))):
    nid = os.path.basename(f)[:-5]
    tid = MAP.get(nid)
    if not tid: continue
    d = json.load(open(f))
    for e in d.get("emulators", []):
        a = (e.get("platforms") or {}).get("android")
        if not a: continue
        la = a.get("launch_arguments", "")
        if "{tags." in la or "--esa" in la or "{file.content}" in la: skipped += 1; continue
        try: toks = shlex.split(la)
        except ValueError: skipped += 1; continue
        comp = action = data = mime = None; extras = []; flags = []; ok = True; i = 0
        while i < len(toks):
            t = toks[i]
            if t == "-n": comp = toks[i+1]; i += 2
            elif t == "-a": action = toks[i+1]; i += 2
            elif t == "-d": data = toks[i+1]; i += 2
            elif t == "-t": mime = toks[i+1]; i += 2
            elif t == "-c": i += 2
            elif t in ("--es", "-e"): extras.append((toks[i+1], "s", toks[i+2])); i += 3
            elif t == "--ez": extras.append((toks[i+1], "z", toks[i+2])); i += 3
            elif t == "--ei": extras.append((toks[i+1], "i", toks[i+2])); i += 3
            elif t.startswith("--activity-") or t.startswith("-f"):
                if t in FLAGS and FLAGS[t] not in flags: flags.append(FLAGS[t])
                i += 1
            else: ok = False; break
        if not ok or not comp or "/" not in comp: skipped += 1; continue
        pkg, act = comp.split("/", 1)
        name = re.sub(r"^Standalone\s+", "", e.get("name", pkg)).strip()
        name = RENAME.get(name, name)
        # RetroArch: Twin builds the core path itself
        if act.endswith("RetroActivityFuture"):
            core = next((v for k, ty, v in extras if k == "LIBRETRO"), None)
            if not core or "{" in core: skipped += 1; continue
            core = core.replace("_libretro_android.so", "").split("/")[-1]
            label = re.sub(r"^RetroArch(64|32)?\s*", "", name) or core
            line = f'Emu({kstr("RetroArch · " + label)}, {kstr(pkg)}, RA_ACT, MAIN, Rom.NONE, raCore = {kstr(core)})'
        else:
            rom = "Rom.NONE"
            if data is not None:
                if "{" not in data: skipped += 1; continue          # fixed data: not a ROM launch
                if "{file.path}" in data: rom = "Rom.FILE"         # a real path, as file://
                # {file.uri}: NeoStation hands over a content:// link (its own file sharer, like
                # Twin's RomProvider), or the folder-access link itself for emulators that need it.
                elif a.get("keep_saf_uri"): rom = "Rom.SAF"
                else: rom = "Rom.PROVIDER"
            ex = []
            for k, ty, v in extras:
                if ty == "s": ex.append(f'{kstr(k)} to {kstr(placeholder(v))}')
                elif ty == "z": ex.append(f'{kstr(k)} to {"true" if v.lower() == "true" else "false"}')
                else:
                    try: ex.append(f'{kstr(k)} to {int(v)}')
                    except ValueError: ok = False
            if not ok: skipped += 1; continue
            act_k = kstr(act)
            action_k = kstr(action) if action else "MAIN"
            mime_k = kstr(mime) if mime else "null"
            exs = f", extras = listOf({', '.join(ex)})" if ex else ""
            if flags: exs += ", flags = " + " or ".join(flags)
            if a.get("m3u_first_disc"): exs += ", m3u = true"
            line = f'Emu({kstr(name)}, {kstr(pkg)}, {act_k}, {action_k}, {rom}, {mime_k}{exs})'
        per.setdefault(tid, [])
        if line not in per[tid]: per[tid].append(line)

with open(out, "w") as o:
    o.write('''package com.twin.launcher

import android.content.Intent

/**
 * More emulators per system: Android package / activity names and how each one wants a game
 * (intent action, data, extras). These launch facts come from NeoStation's emulator list
 * (github.com/misobadev/neostation-frontend, assets/systems): Copyright (C) 2025-2026 Miguel Soto,
 * GNU GPL v3 or later. Only the package and intent details are used. Changed for Twin Launcher on
 * 28 November 2026: turned into Kotlin entries and matched to Twin's systems.
 * Systems.kt puts its own tested entries first, then these, so the best one is picked first.
 * Generated by tools_gen/gen_emudb.py — edit Systems.kt for hand-tuned entries.
 */
object EmuDb {
    private const val RA_ACT = "com.retroarch.browser.retroactivity.RetroActivityFuture"
    private const val MAIN = Intent.ACTION_MAIN

    fun forSystem(id: String): List<Emu> = when (id) {
''')
    for tid in sorted(per):
        o.write(f'        "{tid}" -> listOf(\n')
        for l in per[tid]: o.write(f'            {l},\n')
        o.write('        )\n')
    o.write('        else -> emptyList()\n    }\n}\n')
print("systems", len(per), "entries", sum(len(v) for v in per.values()), "skipped", skipped)
for k in sorted(per): print(k, len(per[k]))
