"""Cuts the launcher icon and in-app logos out of the full logo image.

    python3 scripts/make-logo.py <logo.png> <output folder>

Copy ic_launcher_* to res/drawable-xxxhdpi and logo* to res/drawable-nodpi.
The crop boxes fit the 1536 x 1024 original. sheet.png shows every version for checking.
"""
from PIL import Image, ImageDraw, ImageFilter, ImageChops
import sys
src=Image.open(sys.argv[1]).convert('RGB'); out=sys.argv[2]
# Emblem: dark becomes transparent, and the color is restored, so it sits cleanly on any dark ground.
def lift(im,floor=34):
    px=im.load(); o=Image.new('RGBA',im.size); q=o.load()
    for y in range(im.height):
        for x in range(im.width):
            r,g,b=px[x,y]; m=max(r,g,b); a=max(0,min(255,round((m-floor)*255/(235-floor))))
            q[x,y]=(min(255,r*255//max(m,1)),min(255,g*255//max(m,1)),min(255,b*255//max(m,1)),a) if a else (0,0,0,0)
    return o
box=(285,16,1240,662); e=lift(src.crop(box))
ox,oy=box[:2]; fade=Image.new('L',e.size,0); d=ImageDraw.Draw(fade)
cx,cy=764-ox,480-oy; d.ellipse((cx-425,cy-425,cx+425,cy+425),fill=255); d.polygon([(560-ox,0),(980-ox,0),(1000-ox,330-oy),(540-ox,330-oy)],fill=255)
fade=fade.filter(ImageFilter.GaussianBlur(9)); cut=Image.new('L',e.size,255); d=ImageDraw.Draw(cut)
for i in range(14): d.line([(0,e.height-1-i),(e.width,e.height-1-i)],fill=i*18)
fade=ImageChops.multiply(fade,cut)
e.putalpha(ImageChops.multiply(e.getchannel('A'),fade)); e.save(f'{out}/emblem.png')
def place(side,scale,bg=None):
    w=round(side*scale); h=round(w*e.height/e.width); s=e.resize((w,h),Image.LANCZOS); c=Image.new('RGBA',(side,side),bg or (0,0,0,0)); c.alpha_composite(s,((side-w)//2,(side-h)//2)); return c
fg=place(432,.70); fg.save(f'{out}/ic_launcher_fg.webp',quality=95,method=6)
a=fg.getchannel('A').point(lambda v:min(255,int(v*1.5))if v>70 else 0); mono=Image.new('RGBA',fg.size,(255,255,255,0)); mono.putalpha(a); mono.save(f'{out}/ic_launcher_mono.webp',quality=90,method=6)
BG=(11,6,18,255)
mark=place(288,1.1,BG); m=Image.new('L',(288*4,)*2,0); ImageDraw.Draw(m).rounded_rectangle((0,0,1151,1151),64*4,fill=255); mark.putalpha(m.resize((288,288),Image.LANCZOS)); mark.save(f'{out}/logo_mark.webp',quality=92,method=6)
b=src.crop((250,0,1276,1019)).convert('RGBA'); m=Image.new('L',(b.width*2,b.height*2),0); ImageDraw.Draw(m).rounded_rectangle((2,2,b.width*2-3,b.height*2-3),262*2,fill=255); b.putalpha(m.resize(b.size,Image.LANCZOS)); b=b.resize((720,round(720*b.height/b.width)),Image.LANCZOS); b.save(f'{out}/logo.webp',quality=90,method=6)
# contact sheet: circle and squircle icon, themed icon, in-app marks on light and dark
sheet=Image.new('RGBA',(1500,520),(246,247,243,255)); sheet.paste((14,16,15,255),(750,0,1500,520))
full=Image.new('RGBA',(432,432),BG); full.alpha_composite(fg); vis=full.crop((72,72,360,360))
for x,r in ((20,144),(330,80)):
    k=Image.new('L',vis.size,0); ImageDraw.Draw(k).rounded_rectangle((0,0,287,287),r,fill=255); sheet.paste(vis,(x,20),k)
sheet.paste(vis.resize((48,48),Image.LANCZOS),(20,330)); t=Image.new('RGBA',(432,432),(60,50,90,255)); t.alpha_composite(mono); sheet.paste(t.crop((72,72,360,360)).resize((144,144)),(100,330)); sheet.alpha_composite(mark.resize((120,120)),(260,340)); sheet.alpha_composite(mark.resize((120,120)),(1300,340))
sheet.alpha_composite(b.resize((480,477)),(790,20)); sheet.alpha_composite(b.resize((200,199)),(530,310)); sheet.save(f'{out}/sheet.png')
