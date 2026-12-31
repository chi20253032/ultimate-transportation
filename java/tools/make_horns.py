"""Original horns, computed. Nothing is recorded or taken from a real vehicle."""
import numpy as np, subprocess, sys
R=32000
def env(n,a=.02,r=.12):
    e=np.ones(n); A=int(a*R); B=int(r*R); e[:A]=np.linspace(0,1,A)**.7; e[-B:]*=np.linspace(1,0,B)**1.6; return e
def tone(f,sec,partials,vib=0,detune=0,bend=0):
    t=np.arange(int(sec*R))/R
    f_t=f*(1+vib*np.sin(2*np.pi*5.2*t))*(1-bend*np.exp(-t/.05)); ph=2*np.pi*np.cumsum(f_t)/R
    y=sum(a*np.sin(k*ph+.7*k) for k,a in partials)
    if detune: y=y+sum(a*np.sin(k*ph*(1+detune)+1.3*k) for k,a in partials)
    return y
REED=[(k,1/k**.9*(1.25 if k in (3,4,5) else 1)) for k in range(1,15)]
BRASS=[(k,1/k**1.15*(1.5 if k in (2,3) else 1)) for k in range(1,12)]
SOFT=[(1,1),(2,.55),(3,.32),(4,.14),(5,.08),(6,.04)]
def chord(fs,sec,p,**k): return sum(tone(f,sec,p,**k) for f in fs)*env(int(sec*R))
def air(sec,amount,lo=.25):
    n=np.random.default_rng(7).standard_normal(int(sec*R)); s=np.zeros_like(n); y=0
    for i,x in enumerate(n): y+=lo*(x-y); s[i]=y
    return s*amount*env(int(sec*R))
def join(*parts):
    return np.concatenate(parts)
gap=lambda s:np.zeros(int(s*R))
def hall(y,mix=.18):
    out=np.concatenate([y,np.zeros(int(.35*R))])
    for d,g in ((.031,.5),(.047,.38),(.071,.27),(.113,.2),(.167,.12)):
        k=int(d*R); out[k:]+=mix*2*g*np.concatenate([y,np.zeros(int(.35*R))])[:-k]
    return out
def melody(notes,p,sec,over=.16):
    total=sum(l for _,l in notes)+.8; out=np.zeros(int(total*R)); at=0
    for f,l in notes:
        if f:
            y=tone(f,l+over,p,vib=.003)*env(int((l+over)*R),.012,over)+.6*tone(f*1.5,l+over,p)*env(int((l+over)*R),.012,over)*.5
            i=int(at*R); out[i:i+len(y)]+=y
        at+=l
    return out
def bell(f,sec=1.1):
    t=np.arange(int(sec*R))/R
    return sum(a*np.exp(-t/d)*np.sin(2*np.pi*f*m*t) for m,a,d in ((1,1,.42),(2.76,.6,.22),(5.4,.35,.11),(8.9,.2,.05),(.5,.25,.5)))
S={
 'horn_car': hall(join(chord([415,523],.13,REED),gap(.07),chord([415,523],.34,REED)),.08),
 'horn_big': hall(join(chord([233,294],.75,BRASS,detune=.004)+air(.75,.25)),.12),
 'horn_train': hall(chord([330,392,494],1.15,BRASS,detune=.003,bend=.05)+air(1.15,.5),.25),
 'horn_fast': hall(chord([370,466,554,740],1.25,SOFT,detune=.004,bend=.04)+air(1.25,.35),.3),
 'horn_melody': hall(melody([(587.3,.24),(784,.24),(987.8,.24),(880,.36),(1174.7,.62)],SOFT,0),.28),
 'horn_ship': hall(chord([87,130.5,174],2.3,BRASS,detune=.006,bend=.06)+air(2.3,.6,.12),.3),
}
b=bell(1244); d=np.zeros(int(1.75*R)); d[:len(b)]+=b; k=int(.34*R); d[k:k+len(b)]+=b*.95; S['bell_tram']=d
for name,y in S.items():
    y=np.tanh(1.15*y/np.abs(y).max())*.82
    y[-200:]*=np.linspace(1,0,200)
    p=subprocess.run(['ffmpeg','-y','-loglevel','error','-f','f32le','-ar',str(R),'-ac','1','-i','-','-c:a','libvorbis','-q:a','3','-map_metadata','-1',sys.argv[1]+'/'+name+'.ogg'],input=y.astype('<f4').tobytes(),check=True)
    print(name,round(len(y)/R,2),round(float(np.sqrt((y**2).mean())),3))
