from PIL import Image, ImageDraw, ImageFont
from pathlib import Path
root = Path(__file__).resolve().parents[2]
image = Image.new('RGBA', (256, 256), (0, 0, 0, 0))
draw = ImageDraw.Draw(image)
draw.rounded_rectangle((0, 0, 255, 255), radius=54, fill='#1c2a23')
font = ImageFont.truetype(str(root / 'app/src/main/res/font/instrument_serif.ttf'), 235)
draw.text((126, 124), 'm', font=font, fill='#d5dfd0', anchor='mm')
image.save(root / 'desktop/resources/icon.png')
image.save(root / 'desktop/resources/icon.ico', sizes=[(16,16),(24,24),(32,32),(48,48),(64,64),(128,128),(256,256)])

