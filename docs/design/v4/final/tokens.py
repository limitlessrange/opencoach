#!/usr/bin/env python3
"""v4 token check (system.md section 2): WCAG 2.x contrast + deuteranopia dE (OKLab x100, Machado 2009 sev. 1), 4 variants.
Run: python3 -I tokens.py"""
import math, itertools
def lin(c): c/=255; return c/12.92 if c<=0.04045 else ((c+0.055)/1.055)**2.4
def rgb(h): h=h.lstrip('#'); return [int(h[i:i+2],16) for i in (0,2,4)]
def L(h): r,g,b=map(lin,rgb(h)); return 0.2126*r+0.7152*g+0.0722*b
def cr(a,b): x,y=sorted([L(a),L(b)]); return (y+0.05)/(x+0.05)
M=[[0.367322,0.860646,-0.227968],[0.280085,0.672501,0.047413],[-0.011820,0.042940,0.968881]]
def oklab(l):
    r,g,b=l
    l_=0.4122214708*r+0.5363325363*g+0.0514459929*b; m=0.2119034982*r+0.6806995451*g+0.1073969566*b; s=0.0883024619*r+0.2817188376*g+0.6299787005*b
    l_,m,s=[max(v,0)**(1/3) for v in (l_,m,s)]
    return (0.2104542553*l_+0.7936177850*m-0.0040720468*s, 1.9779984951*l_-2.4285922050*m+0.4505937099*s, 0.0259040371*l_+0.7827717662*m-0.8086757660*s)
def sim(h):
    l=[lin(c) for c in rgb(h)]; return [min(1,max(0,sum(M[i][j]*l[j] for j in range(3)))) for i in range(3)]
def dE(a,b): A=oklab(sim(a)); B=oklab(sim(b)); return 100*math.dist(A,B)

T={
'light':dict(bg='#EEECE9',surface='#FFFFFF',surface2='#F5F3F0',hair='#DDDAD6',band='#E9E6E1',edge='#83807A',bandBg='#DFDBD5',edgeBg='#6F6B65',
  ink='#161310',ink2='#514C46',ink3='#67635C',sleep='#445DAD',hrv='#0D736A',rhr='#85272B',bb='#4B7F27',load='#905100'),
'dark':dict(bg='#0F0E0C',surface='#1B1917',surface2='#262421',hair='#32302C',band='#2D2B27',edge='#898680',bandBg='#34312C',edgeBg='#8E8B85',
  ink='#F3F1EE',ink2='#BEBAB3',ink3='#9F9B94',sleep='#A8BFFC',hrv='#5DDABC',rhr='#E58F92',bb='#AFE393',load='#F2B366'),
'lightIC':dict(bg='#EAE7E4',surface='#FFFFFF',surface2='#F5F3F0',hair='#95928B',band='#E5E2DE',edge='#4B4742',bandBg='#DAD6D0',edgeBg='#4B4742',
  ink='#030303',ink2='#302D28',ink3='#45423C',sleep='#2F448B',hrv='#07564F',rhr='#6C151B',bb='#386616',load='#6E3C00'),
'darkIC':dict(bg='#030303',surface='#151412',surface2='#201F1D',hair='#6C6863',band='#2A2926',edge='#C1BDB7',bandBg='#2E2C29',edgeBg='#C1BDB7',
  ink='#FFFFFF',ink2='#DAD7D2',ink3='#C7C3BD',sleep='#C8D7FD',hrv='#8CEDD4',rhr='#FDB0B1',bb='#CBF8B4',load='#FECE96'),
}
pairs=[('ink','surface'),('ink','bg'),('ink2','surface'),('ink2','bg'),('ink3','surface'),('ink3','bg'),('ink3','band'),('surface','ink'),
 ('edge','surface'),('edge','band'),('bandBg','bg'),('edgeBg','bg'),('edgeBg','bandBg'),('hair','surface'),('surface','bg'),('surface2','surface')]
for m in ['sleep','hrv','rhr','bb','load']: pairs+= [(m,'surface'),(m,'band'),(m,'bg'),(m,'bandBg')]
print('pair', *T.keys(), sep=' | ')
for a,b in pairs: print(f'{a}/{b}', *[f'{cr(t[a],t[b]):.2f}' for t in T.values()], sep=' | ')
for n,t in T.items():
    print(n, {k:t[k] for k in ['rhr','bb']}, ' '.join(f"{a}-{b}:{dE(t[a],t[b]):.1f}" for a,b in itertools.combinations(['sleep','hrv','rhr','bb','load'],2)))

