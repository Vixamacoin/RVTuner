#!/usr/bin/env python3
"""Desktop preview of the RVTuner v2.0 screen.

Mirrors the design-unit layout in TunerUi.java / MainActivity.TunerView
(400 units wide) so proportions, overlaps and clipping can be eyeballed
without a phone. It is a mock of the drawing, not a device screenshot:
fonts and antialiasing differ slightly from Android.
Usage: preview.py [cents] [string-index] [out.png]
"""
import math, sys
from PIL import Image, ImageDraw, ImageFont

S = 3                      # pixels per design unit
W, H = 400, 814            # Galaxy S23 FE content area, roughly
CENTS = float(sys.argv[1]) if len(sys.argv) > 1 else -23.0
IDX = int(sys.argv[2]) if len(sys.argv) > 2 else 1
OUT = sys.argv[3] if len(sys.argv) > 3 else "/tmp/rvtuner-preview.png"

BG=(10,12,19); PANEL=(27,32,48); EDGE=(57,66,90); GREY=(154,164,184)
FAINT=(91,101,121); LIME=(166,226,46); GREEN=(60,224,120); AMBER=(255,201,77)
RED=(255,75,62); BLUE=(96,165,250); WHITE=(255,255,255)
FREQS=[78.91,105.33,140.59,187.68,236.45,315.63]
NOTES=["E2","A2","D3","G3","B3","E4"]; MIDI=[40,45,50,55,59,64]
NAMES=["C","C#","D","D#","E","F","F#","G","G#","A","A#","B"]
LIGHT=[-46,-35,-25,-16,-8.5,0,8.5,16,25,35,46]
METER_CY, METER_R, HEAD_TOP = 362, 178, 452

img = Image.new("RGB", (W*S, H*S), BG)
dr = ImageDraw.Draw(img, "RGBA")
F = {}
def font(size, bold=False, serif=False):
    k=(round(size*S),bold,serif)
    if k not in F:
        path = ("/usr/share/fonts/truetype/dejavu/DejaVuSerif-Bold.ttf" if serif else
                "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf" if bold else
                "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf")
        F[k]=ImageFont.truetype(path, k[0])
    return F[k]
def text(s,x,y,size,color=WHITE,bold=False,serif=False):
    # Android drawText y is the baseline; PIL anchor "ms" is baseline-centred
    dr.text((x*S,y*S), s, font=font(size,bold,serif), fill=color, anchor="ms")
def line(x1,y1,x2,y2,w,color):
    dr.line([x1*S,y1*S,x2*S,y2*S], fill=color, width=max(1,round(w*S)))
def circ(x,y,r,fill=None,edge=None,ew=1.2):
    dr.ellipse([(x-r)*S,(y-r)*S,(x+r)*S,(y+r)*S], fill=fill, outline=edge,
               width=max(1,round(ew*S)))
def rrect(x1,y1,x2,y2,r,fill=None,edge=None,ew=1.4):
    dr.rounded_rectangle([x1*S,y1*S,x2*S,y2*S], r*S, fill=fill, outline=edge,
                         width=max(1,round(ew*S)))
def poly(pts,fill=None,edge=None,ew=2):
    dr.polygon([(x*S,y*S) for x,y in pts], fill=fill)
    if edge: dr.line([(x*S,y*S) for x,y in pts]+[(pts[0][0]*S,pts[0][1]*S)],
                     fill=edge, width=max(1,round(ew*S)), joint="curve")
def cubic(p0,p1,p2,p3,n=28):
    out=[]
    for i in range(n+1):
        t=i/n; u=1-t
        out.append((u**3*p0[0]+3*u*u*t*p1[0]+3*u*t*t*p2[0]+t**3*p3[0],
                    u**3*p0[1]+3*u*u*t*p1[1]+3*u*t*t*p2[1]+t**3*p3[1]))
    return out
def note_name(m): return NAMES[m%12]+str(m//12-1)
def angle(c): return max(-50,min(50,c))/50*88
def polar(cx,cy,r,c):
    a=math.radians(angle(c)); return cx+math.sin(a)*r, cy-math.cos(a)*r
def row_y(top,bottom,row): return top+(bottom-top)*[0.17,0.50,0.83][row]
def pitch_color():
    a=abs(CENTS); return GREEN if a<=5 else AMBER if a<=15 else RED
def active_index(c):
    a=abs(c); edges=[5,12,20,30,40]
    if a<=5: return 5
    step=1
    while step<5 and a>edges[step]: step+=1
    return 5-step if c<0 else 5+step
def is_lit(i,c):
    a=active_index(c)
    return i==5 if a==5 else i<=a if a<5 else i>=a

# top bar
rrect(14,15,108,53,19,PANEL,EDGE); circ(34,34,6,FAINT); text("Auto",71,41,17,GREY,True)
text("RVTuner",200,37,22,WHITE,True)
text("Sponsored by Primeflex Services LLC",200,60,10,BLUE)
circ(364,34,20,PANEL,EDGE,1.4)
for i in range(8):
    a=math.radians(i*45)
    line(364+math.cos(a)*8,34+math.sin(a)*8,364+math.cos(a)*13,34+math.sin(a)*13,4.4,GREY)
circ(364,34,9.5,GREY); circ(364,34,4.2,PANEL)

text(NOTES[IDX],200,152,78,pitch_color(),True)

# meter
cx,cy,r = 200,METER_CY,METER_R
dr.arc([(cx-r)*S,(cy-r)*S,(cx+r)*S,(cy+r)*S],182,358,fill=(42,49,71),width=round(1.6*S))
half=5/50*88
dr.arc([(cx-r)*S,(cy-r)*S,(cx+r)*S,(cy+r)*S],270-half,270+half,
       fill=GREEN if abs(CENTS)<=5 else (30,91,58),width=round(5*S))
for c in range(-50,51,2):
    major = c%10==0; ln = 26 if c==0 else 19 if major else 10
    a=polar(cx,cy,r-ln,c); b=polar(cx,cy,r-4,c)
    line(a[0],a[1],b[0],b[1],3.2 if c==0 else 2.2 if major else 1.2,
         GREEN if c==0 else WHITE if major else (124,134,156))
act=active_index(CENTS)
for i,c in enumerate(LIGHT):
    x,y=polar(cx,cy,r-42,c); center=i==5; lit=is_lit(i,CENTS); rr=9.5 if center else 6.5
    if lit: circ(x,y,rr*1.9,(60,224,120,85) if center else (255,75,62,85 if i==act else 43))
    circ(x,y,rr,(GREEN if center else RED if i==act else (194,58,48)) if lit
         else ((23,59,40) if center else (58,34,38)), WHITE if lit else EDGE,1.2)
text(note_name(MIDI[IDX]-1),36,cy+30,17,GREY,True)
text(note_name(MIDI[IDX]+1),364,cy+30,17,GREY,True)
text("flat",36,cy+50,11,FAINT); text("sharp",364,cy+50,11,FAINT)
a=math.radians(angle(CENTS)); sx,sy=math.sin(a),-math.cos(a); px,py=-sy,sx
poly([(cx+sx*(r-18),cy+sy*(r-18)),(cx+px*4.6,cy+py*4.6),
      (cx-sx*20,cy-sy*20),(cx-px*4.6,cy-py*4.6)],pitch_color())
circ(cx,cy,17,(18,22,36),(74,84,110),2.2); circ(cx,cy,6.5,pitch_color())

hz=FREQS[IDX]*2**(CENTS/1200)
big = "In tune ✓" if abs(CENTS)<=5 else (
    f"{'Tune up ↑' if CENTS<0 else 'Tune down ↓'}  {abs(CENTS):.0f} cents {'flat' if CENTS<0 else 'sharp'}")
text(big,200,cy+46,19,pitch_color(),True)
text(f"{hz:.1f} Hz   •   target {FREQS[IDX]:.2f} Hz",200,cy+70,13.5,GREY)

# headstock
top,bottom = HEAD_TOP, H-86; hb=bottom-44
poly([(cx-43,hb),(cx+43,hb),(cx+48,bottom),(cx-48,bottom)],(43,27,18))
line(cx-45,hb+24,cx+45,hb+24,2.4,(185,192,204))
head=[]
head+=cubic((cx-43,hb),(cx-50,hb-62),(cx-65,top+100),(cx-61,top+50))
head+=cubic((cx-61,top+50),(cx-58,top+12),(cx-30,top),(cx,top+4))
head+=cubic((cx,top+4),(cx+30,top),(cx+58,top+12),(cx+61,top+50))
head+=cubic((cx+61,top+50),(cx+65,top+100),(cx+50,hb-62),(cx+43,hb))
# wood gradient via mask
mask=Image.new("L",(W*S,H*S),0); ImageDraw.Draw(mask).polygon([(x*S,y*S) for x,y in head],fill=255)
grad=Image.new("RGB",(W*S,H*S))
stops=[(0,(107,62,32)),(.32,(169,111,59)),(.52,(192,135,76)),(.78,(138,85,41)),(1,(94,53,27))]
gd=ImageDraw.Draw(grad)
for X in range(int((cx-65)*S),int((cx+65)*S)):
    t=(X/S-(cx-65))/130
    for (t0,c0),(t1,c1) in zip(stops,stops[1:]):
        if t0<=t<=t1:
            f=(t-t0)/(t1-t0); col=tuple(round(c0[i]+(c1[i]-c0[i])*f) for i in range(3)); break
    gd.line([X,0,X,H*S],fill=col)
img.paste(grad,(0,0),mask); dr=ImageDraw.Draw(img,"RGBA")
grain=[(80,42,18,51),(122,74,34,43),(224,170,110,38),(80,42,18,51),(224,170,110,34),
       (94,53,27,43),(80,42,18,51),(224,170,110,38),(122,74,34,43)]
for i,col in enumerate(grain):
    x=cx-52+i*13; sway=5 if i%2==0 else -5
    pts=cubic((x,top-6),(x+sway,top+70),(x-sway,hb-80),(x+sway/2,hb+4))
    for p,q in zip(pts,pts[1:]):
        if mask.getpixel((int(p[0]*S),int(p[1]*S))): line(p[0],p[1],q[0],q[1],3.4 if i%3==0 else 1.8,col)
poly(head,None,(58,33,16),2.6)
text("RV",cx,top+40,23,(232,200,126),True,serif=True)
cover=cubic((cx,hb-38),(cx+13,hb-38),(cx+12,hb-10),(cx+9,hb))+[(cx-9,hb)]+\
      cubic((cx-9,hb),(cx-12,hb-10),(cx-13,hb-38),(cx,hb-38))
poly(cover,(28,20,16))
for row in range(3):
    y=row_y(top,hb,row)
    for side in (-1,1):
        line(cx+side*40,y,cx+side*80,y,5,(142,151,166))
        x1=cx+side*80-(22 if side<0 else 0); x2=cx+side*80+(0 if side<0 else 22)
        rrect(x1,y-10,x2,y+10,9,(216,222,232),(124,134,156),1.3)
slot=[-35,-21,-7,7,21,35]; post=[2,1,0,0,1,2]; widths=[2.6,2.2,1.9,1.5,1.2,1.0]
for i in range(6):
    px_=cx+(-40 if i<3 else 40); py_=row_y(top,hb,post[i])
    col=pitch_color() if i==IDX else (217,176,120) if i<4 else (221,227,236)
    line(cx+slot[i],hb,px_,py_,widths[i],col)
    line(cx+slot[i],hb,cx+slot[i]*1.08,bottom,widths[i],col)
dr.rectangle([(cx-44)*S,(hb-3)*S,(cx+44)*S,(hb+4)*S],fill=(240,230,210))
for row in range(3):
    y=row_y(top,hb,row)
    for side in (-1,1):
        circ(cx+side*40,y,11,(199,206,218),(110,119,137),1.4)
        circ(cx+side*40,y,5.5,(124,134,156),(74,84,110),1)
        circ(cx+side*40-2,y-2,1.8,WHITE)

def button(x,y,i):
    on=i==IDX; r=34 if on else 30
    if on: circ(x,y,r+7,(166,226,46,51))
    circ(x,y+2,r,(0,0,0,102))
    circ(x,y,r,LIME if on else PANEL,(214,245,138) if on else EDGE,1.6)
    text(NOTES[i],x,y+4,23 if on else 20,(20,26,8) if on else WHITE,True)
    text(f"{FREQS[i]:.2f}",x,y+21,10.5,(51,66,15) if on else GREY)
for row in range(3):
    y=row_y(top,hb,row); button(60,y,[2,1,0][row]); button(340,y,[3,4,5][row])

y=H-70
rrect(36,y,364,y+54,27,PANEL,EDGE,1.5)
poly([(68,y+17),(68,y+37),(85,y+27)],LIME)
text("Play correct tone (stereo)",212,y+34,15.5,WHITE,True)
img.save(OUT); print(OUT, img.size)
