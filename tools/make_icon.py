"""Builds the launcher icons.

The world icons, from Gaurav's refined artwork (12 Nov 2026, the "New Refined Logos" PSD), in
tools/icon/, free from the start:

  gta5.png        white O flowing into waypoint purple, grey arrow, on the dark street map
  rdr2.png        parchment O, red arrow, on the dark street map
  gta6.png        glowing white O on the Vice sunset with palms
  algo.png        Algothrim, Gaurav's own world: the O on his black stage, lit crimson
  mask.png        the O and arrow in white on black (the same for every icon)

The icon set he picked on 17 Dec 2026 (Work/Ongoing Apps Assets/Overworld Maps/New Icons/Final
Set), in tools/icon/art/, at 1536 px:

  overworld.webp        Real Roads, the app's own icon (the car's launcher, Settings > Apps, Play)
  overworld_1..3.webp   Cartographer, Portal, Four Worlds: kilometres in all worlds together
  <world>_1..3.webp     each world's three, unlocked by kilometres in that world (IconUnlocks.kt)
  gta5_chop, rdr2_gang, gta6_macca.webp   the bonus icons, free like Macca always was

Every icon's O sits exactly on mask.png (checked 17 Dec; Deadeye, Last Ride, Ocean Drive and
Offshore were scaled about their O to fit). Check a new one the same way before adding it.

The world icons are flat, so each is cut into Android's adaptive layers with the mask:
  background  the artwork with the O painted out (inpainted), full bleed
  foreground  the artwork's own pixels where the O is
The set's art has things crossing the O (Chop's head, the Portal road, the Gang, a boat), which a
cut would tear when a launcher moves the layers, so it goes whole into the background with an
empty foreground. For all of them:
  monochrome  the O and arrow as one white silhouette (Android tints themed icons)
Each is placed at the tested 85% of the 108 dp canvas: the mark spans 61% of the artwork, so it is
about 56 dp across, inside the 66 dp safe zone.

Writes, for each icon <id>, as WebP (23 icons in PNG would add some 10 MB to the app):
  android/app/src/main/res/mipmap-<dpi>/ic_launcher_<id>_{background,foreground,monochrome}.webp
  android/app/src/main/res/mipmap-anydpi-v26/ic_launcher_<id>.xml
  android/app/src/main/res/drawable-nodpi/app_icon_<id>.webp  (Settings' picture of the icon)
plus ic_launcher.xml (the app's own icon: Real Roads) and the 512 px Play Store icon.
Run: python tools/make_icon.py   (needs Pillow, numpy, scipy, opencv-python), then make_debug_icon.py.
"""
import os
from pathlib import Path

import cv2
import numpy as np
from PIL import Image
from scipy import ndimage

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "android" / "app" / "src" / "main" / "res"
ART = ROOT / "tools" / "icon"
PLACEMENT = 0.85
S = 1728  # 432 px (xxxhdpi, 108 dp) at 4x
DENSITIES = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
# Cut into layers along the O.
WORLD_ICONS = {"gta5": "gta5.png", "rdr2": "rdr2.png", "gta6": "gta6.png", "algo": "algo.png"}
# Whole, in the background.
SET_ICONS = [
    "overworld", "overworld_1", "overworld_2", "overworld_3",
    "gta5_1", "gta5_2", "gta5_3", "gta5_chop",
    "rdr2_1", "rdr2_2", "rdr2_3", "rdr2_gang",
    "gta6_1", "gta6_2", "gta6_3", "gta6_macca",
    "algo_1", "algo_2", "algo_3",
]
ALL_ICONS = list(WORLD_ICONS) + SET_ICONS
APP_ICON = "overworld"  # Real Roads, the "main icon" of his set (17 Dec)

mask_luma = np.asarray(Image.open(ART / "mask.png").convert("L")).astype(np.float32)
# The mask's faint map lines sit under 45; the O is 255 with an antialiased rim.
mark_alpha = np.clip((mask_luma - 45) / (255 - 45), 0, 1)
core = mask_luma > 128
A = mask_luma.shape[0]


def grow(m: np.ndarray, px: int) -> np.ndarray:
    return ndimage.binary_dilation(m, iterations=px)


def feather(m: np.ndarray, sigma: float) -> np.ndarray:
    return np.clip(ndimage.gaussian_filter(m.astype(np.float32), sigma) * 1.6, 0, 1) if sigma else m.astype(np.float32)


def placed(layer: Image.Image, border) -> Image.Image:
    """The artwork at PLACEMENT of the canvas, centred; the rim outside it continues the edge."""
    size = round(S * PLACEMENT)
    pad = (S - size) // 2
    arr = np.asarray(layer.resize((size, size), Image.LANCZOS))
    out = cv2.copyMakeBorder(arr, pad, S - size - pad, pad, S - size - pad, border)
    return Image.fromarray(out, layer.mode)


def save_webp(img: Image.Image, path: Path, lossless: bool = False):
    # A PNG of the same name left from before would be a duplicate resource.
    path.with_suffix(".png").unlink(missing_ok=True)
    if lossless:
        img.save(path, lossless=True, quality=100, method=6)
    else:
        img.save(path, quality=92, method=6)


def write_layers(icon_id: str, background: Image.Image, foreground: Image.Image, monochrome: Image.Image):
    for dens, px in DENSITIES.items():
        folder = RES / f"mipmap-{dens}"
        os.makedirs(folder, exist_ok=True)
        save_webp(background.resize((px, px), Image.LANCZOS), folder / f"ic_launcher_{icon_id}_background.webp")
        save_webp(foreground.resize((px, px), Image.LANCZOS), folder / f"ic_launcher_{icon_id}_foreground.webp")
        save_webp(monochrome.resize((px, px), Image.LANCZOS), folder / f"ic_launcher_{icon_id}_monochrome.webp", lossless=True)


def adaptive_xml(layers: str, note: str) -> str:
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        f"<!-- Built by tools/make_icon.py from tools/icon/{note}. -->\n"
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
        f'    <background android:drawable="@mipmap/ic_launcher_{layers}_background" />\n'
        f'    <foreground android:drawable="@mipmap/ic_launcher_{layers}_foreground" />\n'
        f'    <monochrome android:drawable="@mipmap/ic_launcher_{layers}_monochrome" />\n'
        "</adaptive-icon>\n"
    )


# Settings' picture of each icon: what a launcher shows, the middle 72 of the 108 dp.
def preview(full: Image.Image) -> Image.Image:
    size = round(S * PLACEMENT)
    window = 72 / 108 * S / size  # share of the artwork inside the visible window
    w = full.width * window
    box = ((full.width - w) / 2, (full.height - w) / 2, (full.width + w) / 2, (full.height + w) / 2)
    return full.crop(tuple(round(v) for v in box)).resize((256, 256), Image.LANCZOS)


def source(icon_id: str) -> tuple[np.ndarray, str]:
    note = WORLD_ICONS.get(icon_id) or f"art/{icon_id}.webp"
    art = Image.open(ART / note).convert("RGB")
    if art.size != (A, A):
        art = art.resize((A, A), Image.LANCZOS)
    return np.asarray(art), note


os.makedirs(RES / "mipmap-anydpi-v26", exist_ok=True)
os.makedirs(RES / "drawable-nodpi", exist_ok=True)
mono = (mark_alpha * 255).astype(np.uint8)
mono_img = placed(Image.fromarray(np.dstack([np.full_like(mono, 255)] * 3 + [mono]), "RGBA"), cv2.BORDER_CONSTANT)
for icon_id in ALL_ICONS:
    art8, note = source(icon_id)
    if icon_id in WORLD_ICONS:
        # Background: the O painted out with what surrounds it, so a launcher's parallax never
        # shows a second O behind the first.
        hole = grow(core, 6).astype(np.uint8) * 255
        background = cv2.inpaint(art8, hole, 14, cv2.INPAINT_TELEA)
        # Foreground: the artwork's own pixels a hair beyond the O's edge, so its antialiasing and
        # glow come out exactly as drawn; the feather lands where background and artwork agree.
        alpha = np.maximum(feather(grow(core, 3), 1.4), grow(core, 2))
        fg = np.dstack([art8, (alpha * 255).astype(np.uint8)])
        comp = background.astype(np.float32) * (1 - alpha[..., None]) + art8.astype(np.float32) * alpha[..., None]
        err = np.abs(comp - art8).max(axis=2)
        print(f"{icon_id:11s} cut along the O, rebuilt vs artwork: mean {err.mean():.2f}, 99.9% {np.percentile(err, 99.9):.1f}")
    else:
        background = art8
        fg = np.zeros((A, A, 4), np.uint8)
        print(f"{icon_id:11s} whole")
    write_layers(
        icon_id,
        placed(Image.fromarray(background, "RGB"), cv2.BORDER_REFLECT),
        placed(Image.fromarray(fg, "RGBA"), cv2.BORDER_CONSTANT),
        mono_img,
    )
    (RES / "mipmap-anydpi-v26" / f"ic_launcher_{icon_id}.xml").write_text(adaptive_xml(icon_id, note), encoding="utf-8")
    save_webp(preview(Image.fromarray(art8, "RGB")), RES / "drawable-nodpi" / f"app_icon_{icon_id}.webp")

# The app's own icon (Settings > Apps, the share sheet, the car's launcher) and the Play Store's:
# the artwork itself, full square (Play rounds the corners itself).
(RES / "mipmap-anydpi-v26" / "ic_launcher.xml").write_text(adaptive_xml(APP_ICON, source(APP_ICON)[1]), encoding="utf-8")
Image.fromarray(source(APP_ICON)[0], "RGB").resize((512, 512), Image.LANCZOS).save(ROOT / "android" / "playstore-icon-512.png", optimize=True)
print("app icon:", APP_ICON)
