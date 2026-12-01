"""Extract the supplied ScanPay mark and generate Android launcher resources."""
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "app/src/main/res"
source = Image.open(ROOT / "ScanPay_Logo.png").convert("RGB")
# The wordmark is separate; the QR symbol stays legible at launcher sizes.
mark = source.crop((168, 350, 530, 632)).convert("RGBA")
pixels = mark.load()
for y in range(mark.height):
    for x in range(mark.width):
        r, g, b, _ = pixels[x, y]
        # Remove the dark photographic backdrop while preserving antialiasing.
        alpha = round(255 * max(0, min(1, (max(r, g) - 28) / 90)))
        pixels[x, y] = (r, g, b, alpha)

foreground = Image.new("RGBA", (432, 432))
scaled = mark.resize((260, 203), Image.Resampling.LANCZOS)
foreground.alpha_composite(scaled, (86, 114))
target = RES / "drawable-nodpi"
target.mkdir(parents=True, exist_ok=True)
foreground.save(target / "ic_launcher_foreground.png")

for density, size in {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}.items():
    folder = RES / f"mipmap-{density}"
    folder.mkdir(parents=True, exist_ok=True)
    icon = Image.new("RGBA", (size, size), "#030B20")
    logo = mark.resize((round(size * .76), round(size * .59)), Image.Resampling.LANCZOS)
    icon.alpha_composite(logo, ((size - logo.width) // 2, (size - logo.height) // 2))
    icon.save(folder / "ic_launcher.png")
    mask = Image.new("L", (size, size))
    ImageDraw.Draw(mask).ellipse((0, 0, size - 1, size - 1), fill=255)
    icon.putalpha(mask)
    icon.save(folder / "ic_launcher_round.png")

preview = Image.new("RGBA", (432, 432), "#030B20")
preview.alpha_composite(foreground)
preview.save(ROOT / "tools/launcher_preview.png")
