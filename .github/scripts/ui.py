#!/usr/bin/env python3
"""Små UI-hjälpare för röktestet i emulatorn (uiautomator via adb).

  ui.py tap --text "Edit"            tryck på ett element med exakt text
  ui.py tap --desc "Switch camera"   tryck på ett element med innehållsbeskrivning
  ui.py exists --contains "SNC"      finns det något som innehåller texten?
  ui.py exists --text "PHOTO" --selected   är elementet valt (t.ex. aktivt kameraläge)?
  ui.py exists --text "Colour" --checked   är valet markerat (Compose-val med Role.RadioButton)?
  ui.py swipe --text "PHOTO" --dx=-160     svep i sidled från elementets mitt
  ui.py swipe --y 0.4 --dx=-0.35           svep i sidled mitt på skärmen (dx som andel av bredden)
  ui.py tap --desc "Red" --fx 0          tryck längst till vänster på ett element (t.ex. ett reglage)
  ui.py hold --desc "Shutter" --ms 4000  håll in ett element (långt tryck) i --ms millisekunder
  ui.py rgb [bild.png] --region 0.1,0.2,0.9,0.4   medelfärg R G B i ett område (andel av bilden)
  ui.py dump                         skriv ut allt som syns på skärmen
  ui.py text-image fil.png           skapa en testbild med text (för textigenkänning)
"""
import argparse
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET


def adb(*args, timeout=60):
    return subprocess.run(["adb", *args], capture_output=True, text=True, timeout=timeout)


def screen_size():
    out = adb("shell", "wm", "size").stdout
    sizes = re.findall(r"(\d+)x(\d+)", out)
    if not sizes:
        return 1080, 2400
    w, h = sizes[-1]
    return int(w), int(h)


def dump():
    for _ in range(4):
        r = adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
        if "dumped" in (r.stdout + r.stderr).lower():
            xml = adb("exec-out", "cat", "/sdcard/ui.xml").stdout
            try:
                return ET.fromstring(xml)
            except ET.ParseError:
                pass
        time.sleep(1)
    return None


def bounds(node):
    nums = list(map(int, re.findall(r"-?\d+", node.get("bounds", ""))))
    return nums if len(nums) == 4 else None


def visible(node, w, h):
    b = bounds(node)
    if not b:
        return False
    x1, y1, x2, y2 = b
    cx, cy = (x1 + x2) // 2, (y1 + y2) // 2
    return x2 > x1 and y2 > y1 and 0 <= cx < w and 0 <= cy < h


def find(root, args, w, h):
    # --below: bara träffar som ligger under (och efter) en synlig rubrik med den texten,
    # t.ex. "Off" i rutnätsvalet och inte "Off" i ett ljudval längre upp
    below = getattr(args, "below", None)
    floor = None
    if below is not None:
        for n in root.iter("node"):
            if (n.get("text", "") or "") == below and visible(n, w, h) and bounds(n):
                floor = bounds(n)[3]
                break
        if floor is None:
            return None
    for n in root.iter("node"):
        if floor is not None and (bounds(n) is None or bounds(n)[1] < floor):
            continue
        t = n.get("text", "") or ""
        d = n.get("content-desc", "") or ""
        hit = (
            (args.text is not None and t == args.text)
            or (args.desc is not None and d == args.desc)
            or (args.contains is not None and (args.contains in t or args.contains in d))
        )
        if hit and getattr(args, "selected", False) and n.get("selected") != "true":
            continue
        # Compose-val med Role.RadioButton syns som "checked", inte "selected"
        if hit and getattr(args, "checked", False) and n.get("checked") != "true":
            continue
        if hit and visible(n, w, h):
            return n
    return None


def describe(root):
    items = []
    if root is None:
        return "(uiautomator dump misslyckades)"
    for n in root.iter("node"):
        t = n.get("text", "")
        d = n.get("content-desc", "")
        if t or d:
            sel = (" selected" if n.get("selected") == "true" else "") + (" checked" if n.get("checked") == "true" else "")
            items.append(f"text={t!r} desc={d!r} bounds={n.get('bounds')}{sel}")
    return "\n".join(items)


def signature(root):
    """Vad som syns (text och läge) – för att se om sidan rörde sig efter ett svep."""
    if root is None:
        return None
    return tuple((n.get("text", ""), n.get("content-desc", ""), n.get("bounds")) for n in root.iter("node")
                 if n.get("text") or n.get("content-desc"))


def wait_for(args):
    w, h = screen_size()
    deadline = time.time() + args.timeout
    root = None
    attempt = 0
    down = True       # rulla nedåt först
    last = None
    while True:
        t0 = time.time()
        root = dump()
        sig = signature(root)
        print(f"[ui] försök {attempt + 1}: {'ingen dump' if root is None else f'{len(sig)} element'} ({time.time() - t0:.1f} s)",
              file=sys.stderr)
        if root is not None:
            node = find(root, args, w, h)
            if node is not None:
                return node, root
        if time.time() > deadline:
            return None, root
        attempt += 1
        if args.scroll:
            # Rörde sig sidan inte efter förra svepet är vi i botten (eller toppen): byt riktning
            if last is not None and sig == last:
                down = not down
                print(f"[ui] sidan står still – rullar {'nedåt' if down else 'uppåt'}", file=sys.stderr)
            last = sig
            y1, y2 = (int(h * 0.75), int(h * 0.3)) if down else (int(h * 0.3), int(h * 0.75))
            adb("shell", "input", "swipe", str(w // 2), str(y1), str(w // 2), str(y2), "300")
            time.sleep(0.8)
        else:
            time.sleep(1)


def target(args):
    return args.text if args.text is not None else args.desc if args.desc is not None else args.contains


def main():
    p = argparse.ArgumentParser()
    p.add_argument("cmd", choices=["tap", "exists", "swipe", "hold", "rgb", "dump", "text-image"])
    p.add_argument("path", nargs="?")
    p.add_argument("--text")
    p.add_argument("--desc")
    p.add_argument("--contains")
    p.add_argument("--below")
    p.add_argument("--timeout", type=float, default=8)
    p.add_argument("--scroll", action="store_true")
    p.add_argument("--selected", action="store_true")
    p.add_argument("--checked", action="store_true")
    p.add_argument("--dx", type=float, default=0)
    p.add_argument("--y", type=float, default=0.4)
    p.add_argument("--ms", type=int, default=600)
    p.add_argument("--fx", type=float, default=0.5)
    p.add_argument("--region", default="0,0,1,1")
    args = p.parse_args()

    if args.cmd == "rgb":
        import io
        from PIL import Image
        if args.path:
            img = Image.open(args.path)
        else:
            png = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout
            img = Image.open(io.BytesIO(png))
        img = img.convert("RGB")
        x1, y1, x2, y2 = (float(v) for v in args.region.split(","))
        w, h = img.size
        crop = img.crop((int(x1 * w), int(y1 * h), int(x2 * w), int(y2 * h))).resize((64, 64))
        px = list(crop.getdata())
        r = sum(p[0] for p in px) / len(px)
        g = sum(p[1] for p in px) / len(px)
        b = sum(p[2] for p in px) / len(px)
        print(f"{r:.0f} {g:.0f} {b:.0f}")
        return 0

    if args.cmd == "swipe" and target(args) is None:
        w, h = screen_size()
        dx = int(args.dx * w) if abs(args.dx) < 1 else int(args.dx)
        x, y = w // 2, int(h * args.y)
        adb("shell", "input", "swipe", str(x), str(y), str(x + dx), str(y), str(args.ms))
        print(f"[ui] svepte {dx:+d} px vid y={y}")
        return 0

    if args.cmd == "dump":
        print(describe(dump()))
        return 0

    if args.cmd == "text-image":
        from PIL import Image, ImageDraw, ImageFont
        img = Image.new("RGB", (1500, 1100), "white")
        draw = ImageDraw.Draw(img)
        try:
            font = ImageFont.truetype("DejaVuSans.ttf", 76)
        except OSError:
            font = ImageFont.load_default(size=76)
        lines = ["Hello from SNC Camera", "www.example.com", "+46 70 123 45 67", "Developer: Claes Sundman"]
        for i, line in enumerate(lines):
            draw.text((90, 140 + i * 220), line, fill="black", font=font)
        img.save(args.path)
        return 0

    node, root = wait_for(args)
    if node is None:
        print(f"[ui] HITTADE INTE: {target(args)!r}. Synligt på skärmen:\n{describe(root)}\n")
        return 1
    if args.cmd == "tap":
        x1, y1, x2, y2 = bounds(node)
        x = int(x1 + max(0.0, min(1.0, args.fx)) * (x2 - x1 - 1))
        adb("shell", "input", "tap", str(x), str((y1 + y2) // 2))
        print(f"[ui] tryckte på {target(args)!r} vid {node.get('bounds')}")
    elif args.cmd == "hold":
        x1, y1, x2, y2 = bounds(node)
        x, y = (x1 + x2) // 2, (y1 + y2) // 2
        # Svep till samma punkt = långt tryck
        adb("shell", "input", "swipe", str(x), str(y), str(x), str(y), str(args.ms), timeout=60 + args.ms // 1000)
        print(f"[ui] höll in {target(args)!r} i {args.ms} ms vid {node.get('bounds')}")
    elif args.cmd == "swipe":
        w, _ = screen_size()
        x1, y1, x2, y2 = bounds(node)
        x, y = (x1 + x2) // 2, (y1 + y2) // 2
        dx = int(args.dx * w) if abs(args.dx) < 1 else int(args.dx)
        adb("shell", "input", "swipe", str(x), str(y), str(x + dx), str(y), str(args.ms))
        print(f"[ui] svepte {dx:+d} px från {target(args)!r} vid {node.get('bounds')}")
    else:
        print(f"[ui] hittade {target(args)!r}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
