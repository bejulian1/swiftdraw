#!/usr/bin/env python3
"""Render the 1280 × 420 README banner with Pillow and DejaVu Sans."""

from PIL import Image, ImageDraw, ImageFont

from icons import AMBER, CYAN, ROOT, draw_emblem

WIDTH, HEIGHT, SCALE = 1280, 420, 3


def main():
    background = Image.new("RGB", (WIDTH, HEIGHT))
    # A horizontal slate wash leaves the type on a quiet field.
    wash = ImageDraw.Draw(background)
    for x in range(WIDTH):
        t = x / WIDTH
        wash.line((x, 0, x, HEIGHT), fill=(round(14 + 9*t), round(25 + 20*t), round(36 + 19*t)))
    image = background.resize((WIDTH * SCALE, HEIGHT * SCALE))
    draw = ImageDraw.Draw(image)

    def line(points, color, width=1):
        draw.line([(x * SCALE, y * SCALE) for x, y in points], fill=color, width=width * SCALE)

    def label(x, y, value, font, color):
        draw.text((x * SCALE, y * SCALE), value, font=font, fill=color, anchor="lt")

    def font(face, size):
        return ImageFont.truetype(f"DejaVuSans{face}.ttf", size * SCALE)

    def frame(x, y, width, height, cut):
        return [(x + cut, y), (x + width, y), (x + width, y + height - cut),
                (x + width - cut, y + height), (x, y + height), (x, y + cut), (x + cut, y)]

    for x in range(754, WIDTH, 24):
        for y in range(18, HEIGHT, 24):
            left, top = x * SCALE, y * SCALE
            draw.rectangle((left, top, left + SCALE, top + SCALE), fill="#35515D")

    # Staggered outlines follow the direction of the folds in the icon.
    for x, y, color in [(814, 110, "#355463"), (835, 94, "#497687"), (856, 78, "#69919C")]:
        points = frame(x, y, 294, 236, 28)
        draw.polygon([(px * SCALE, py * SCALE) for px, py in points], fill="#192F3D")
        line(points, color)
    line([(856, 137), (856, 106), (884, 78), (932, 78)], CYAN, 2)
    line([(1090, 314), (1122, 314), (1150, 286), (1150, 270)], AMBER, 2)
    draw_emblem(draw, 883 * SCALE, 86 * SCALE, 223 * SCALE)

    title = font("-Bold", 101)
    body = font("", 30)
    detail = font("", 24)
    badge = font("Mono", 17)
    line([(69, 69), (127, 69)], CYAN, 4)
    line([(134, 69), (150, 69)], AMBER, 4)
    label(62, 100, "SwiftDraw", title, "#F1F6F8")
    label(69, 215, "Immediate-Mode & CPU Render Optimizer", body, "#DBE9ED")
    label(69, 261, "for Minecraft 26.3 · Fabric + Vulkan", detail, "#ABC4CE")

    x = 69
    for value, color in [("v0.1.0", CYAN), ("MIT", AMBER),
                         ("Sodium & Lightshade compatible", "#D3E4E9")]:
        width = round(badge.getlength(value) / SCALE) + 28
        draw.rounded_rectangle((x*SCALE, 323*SCALE, (x+width)*SCALE, 359*SCALE),
                               radius=6*SCALE, fill="#1C303D", outline="#48606D", width=SCALE)
        draw.text(((x+width/2)*SCALE, 341*SCALE), value, font=badge, fill=color, anchor="mm")
        x += width + 9

    path = ROOT / "docs/images/banner.png"
    path.parent.mkdir(parents=True, exist_ok=True)
    image.resize((WIDTH, HEIGHT), Image.Resampling.LANCZOS).save(path)


if __name__ == "__main__":
    main()
