#!/usr/bin/env python3
"""Draw the SwiftDraw emblem and save its 64 px Fabric icon. Requires Pillow."""

from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
INK = "#152633"
CYAN = "#69E7EF"
AMBER = "#FFBC65"


def draw_emblem(draw, x, y, size):
    """Draw two folded ribbons from a 64-unit master on the caller's canvas."""
    def face(points, color):
        draw.polygon([(round(x + px * size / 64), round(y + py * size / 64))
                      for px, py in points], fill=color)

    # The leading edge shares its fold with the darker return face.
    face([(20, 10), (39, 10), (60, 32), (41, 32)], CYAN)
    face([(41, 32), (60, 32), (39, 54), (20, 54)], "#209DB6")
    face([(3, 21), (20, 21), (30, 32), (13, 32)], AMBER)
    face([(13, 32), (30, 32), (20, 43), (3, 43)], "#DC874A")


def main():
    scale = 8
    size = 64 * scale
    image = Image.new("RGBA", (size, size))
    draw = ImageDraw.Draw(image)
    draw.rounded_rectangle((0, 0, size - 1, size - 1), radius=11 * scale, fill=INK)
    draw_emblem(draw, 3 * scale, 3 * scale, 58 * scale)
    path = ROOT / "src/main/resources/assets/swiftdraw/icon.png"
    path.parent.mkdir(parents=True, exist_ok=True)
    image.resize((64, 64), Image.Resampling.LANCZOS).save(path)


if __name__ == "__main__":
    main()
