package com.jithish.jarvis.persona

/** What the graphics chip runs for a character. Made for OpenGL ES 3.0, which every phone and Google TV since 2014 has. */
internal object Shaders {
    const val BODY_V = """#version 300 es
precision highp float;
layout(location=0) in vec4 aPos; layout(location=1) in vec4 aNor; layout(location=2) in vec4 aA; layout(location=3) in vec4 aB;
uniform vec4 uBone[72]; uniform mat4 uCam; uniform vec4 uFace[4]; uniform vec4 uGeo[4]; uniform vec4 uNow;
out vec3 vPos; out vec3 vNor; out vec3 vBind; out vec3 vBindN; out float vAo; flat out int vStuff;
void main(){
  vec3 p=aPos.xyz*4.0; vec3 n=normalize(aNor.xyz); int s=int(aA.y*255.0+0.5);
  vBind=p; vBindN=n;
  if(s==0){ // the jaw goes with the mouth, the cheeks with a smile
    vec3 q=p-uGeo[0].xyz; float front=smoothstep(0.0,0.35,q.z);
    float jaw=smoothstep(-0.24,-0.50,q.y)*front; p.y-=jaw*uFace[2].y*0.075; p.z-=jaw*uFace[2].y*0.012;
    float ch=exp(-dot(vec2(abs(q.x)-0.33,q.y+0.17),vec2(abs(q.x)-0.33,q.y+0.17))*42.0)*front; p+=n*ch*max(uFace[3].x,0.0)*0.028;
  }
  int a=int(aA.z*255.0+0.5)*3; int b=int(aA.w*255.0+0.5)*3; float w=aB.x;
  vec4 r0=mix(uBone[a],uBone[b],w), r1=mix(uBone[a+1],uBone[b+1],w), r2=mix(uBone[a+2],uBone[b+2],w);
  vec4 h=vec4(p,1.0); vec3 q=vec3(dot(r0,h),dot(r1,h),dot(r2,h));
  vec3 m=vec3(dot(r0.xyz,n),dot(r1.xyz,n),dot(r2.xyz,n));
  vPos=q; vNor=m; vAo=aA.x; vStuff=s; gl_Position=uCam*vec4(q,1.0);
}"""

    const val BODY_F = """#version 300 es
precision highp float;
in vec3 vPos; in vec3 vNor; in vec3 vBind; in vec3 vBindN; in float vAo; flat in int vStuff; out vec4 o;
uniform vec4 uFace[4]; uniform vec4 uGeo[4]; uniform vec4 uNow; uniform vec4 uPaint[16]; uniform vec4 uMake[16]; uniform vec4 uGlow[2]; uniform vec4 uEye; uniform vec4 uOcc[2];
#define openL uFace[0].x
#define openR uFace[0].y
#define squint uFace[0].z
#define pupil uFace[0].w
#define gaze uFace[1].xy
#define browUp uFace[1].zw
#define browTilt uFace[2].x
#define mOpen uFace[2].y
#define mWide uFace[2].z
#define mRound uFace[2].w
#define smile uFace[3].x
#define blush uFace[3].y
#define level uFace[3].z
#define heartEyes uFace[3].w
vec3 lin(vec3 c){return c*c*(c*0.305306+0.682171)+c*0.012523;}
float hash(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
float noise(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.0-2.0*f);return mix(mix(hash(i),hash(i+vec2(1,0)),f.x),mix(hash(i+vec2(0,1)),hash(i+vec2(1,1)),f.x),f.y);}
float cov(float d){float w=max(fwidth(d),1e-5);return clamp(0.5-d/w,0.0,1.0);} // 1 inside
// A photo studio to be mirrored: two big soft lamps, a bright ceiling, a dim floor.
vec3 room(vec3 r,float rough){
  float b=mix(0.02,0.5,rough);
  vec3 c=mix(vec3(0.10,0.11,0.13),vec3(0.42,0.50,0.62),smoothstep(-0.5-b,0.9+b,r.y));
  float l1=smoothstep(0.30+b,0.14-b*0.2,length((r.xy-vec2(-0.55,0.52))*vec2(1.0,0.7)))*step(0.0,r.z+b);
  float l2=smoothstep(0.22+b,0.08-b*0.2,abs(r.x-0.80))*smoothstep(0.75,0.5,abs(r.y-0.1));
  return c+vec3(3.0,2.8,2.6)*l1*mix(1.0,0.35,rough)+vec3(0.9,1.2,1.6)*l2*mix(1.0,0.4,rough);
}
struct S{vec3 a; float rough; float metal; float coat; float sheen; vec3 e; vec3 n; float skin; float aoK;};
float ndf(float nh,float a){float a2=a*a;float d=nh*nh*(a2-1.0)+1.0;return a2/(3.14159*d*d+1e-5);}
vec3 shade(S s,vec3 v,float ao){
  vec3 n=s.n; float nv=clamp(dot(n,v),0.001,1.0);
  vec3 L=normalize(vec3(-0.48,0.72,0.72)); vec3 F=normalize(vec3(0.85,0.18,0.55));
  float nl=dot(n,L), nf=dot(n,F);
  vec3 f0=mix(vec3(0.04),s.a,s.metal); vec3 dcol=s.a*(1.0-s.metal);
  vec3 wrap=mix(vec3(0.12),vec3(0.38,0.21,0.15),s.skin);
  vec3 dif=max((vec3(nl)+wrap)/(1.0+wrap),0.0)*vec3(1.0,0.96,0.91)*1.55;
  dif+=max((vec3(nf)+wrap)/(1.0+wrap),0.0)*vec3(0.55,0.72,1.0)*0.42;
  vec3 amb=mix(vec3(0.34,0.29,0.27),vec3(0.62,0.72,0.88),n.y*0.5+0.5)*0.62;
  vec3 aoc=pow(vec3(max(ao,0.02)),mix(vec3(1.0),vec3(0.72,1.0,1.12),s.skin));
  vec3 c=dcol*(dif*mix(aoc,vec3(1.0),0.30)+amb*aoc);
  vec3 h=normalize(L+v); float a=max(s.rough*s.rough,0.02);
  vec3 fr=f0+(1.0-f0)*pow(1.0-max(dot(h,v),0.0),5.0);
  float vis=0.25/max(max(nl,0.0)*nv+0.08,0.1);
  c+=fr*min(ndf(max(dot(n,h),0.0),a)*vis,8.0)*max(nl,0.0)*2.2*mix(ao,1.0,0.4);
  vec3 r=reflect(-v,n); float fe=pow(1.0-nv,5.0);
  vec3 env=room(r,s.rough); c+=env*(f0+(max(vec3(1.0-s.rough),f0)-f0)*fe)*mix(0.35,1.0,s.metal)*ao;
  if(s.coat>0.0){float kf=0.04+0.96*fe; c=mix(c,c*(1.0-kf),s.coat)+room(r,0.05)*kf*s.coat*1.15*mix(ao,1.0,0.3)+s.coat*kf*vec3(0.0); c+=s.coat*0.04*min(ndf(max(dot(n,h),0.0),0.004),60.0)*max(nl,0.0)*0.4;}
  c+=s.sheen*dcol*pow(1.0-nv,2.5)*1.6*vec3(0.8,0.9,1.1)*mix(ao,1.0,0.3);
  // Light from behind, so it stands clear of any wallpaper.
  float rimL=pow(1.0-nv,2.6)*smoothstep(-0.2,0.7,dot(n,normalize(vec3(0.75,0.35,-0.55))));
  float rimR=pow(1.0-nv,2.6)*smoothstep(-0.2,0.7,dot(n,normalize(vec3(-0.8,0.25,-0.5))));
  c+=(uGlow[0].rgb*rimL*1.25+mix(uGlow[1].rgb,vec3(1.0),0.4)*rimR*0.75)*mix(ao,1.0,0.35)*(0.65+0.35*uNow.w);
  return c+s.e;
}
vec3 tone(vec3 x){x*=0.86; return clamp((x*(2.51*x+0.03))/(x*(2.43*x+0.59)+0.14),0.0,1.0);}
vec3 screen(vec3 c){return pow(c,vec3(1.0/2.2));}

float heart(vec2 p){p.y+=0.25;p.x=abs(p.x);if(p.y+p.x>1.0)return length(p-vec2(0.25,0.75))-0.3536;return min(length(p-vec2(0.0,1.0)),length(p-0.5*max(p.x+p.y,0.0)))*sign(p.x-p.y);}

// ---- the person's face, painted on the head ----
void face(inout S s,vec3 q){
  vec4 E=uGeo[1]; vec2 M=uGeo[2].xy; float front=smoothstep(0.05,0.2,q.z);
  // rosy cheeks, warm nose and ears
  float ck=exp(-dot(vec2(abs(q.x)-0.345,(q.y+0.185)*1.25),vec2(abs(q.x)-0.345,(q.y+0.185)*1.25))*60.0)*front;
  s.a=mix(s.a,lin(vec3(0.84,0.36,0.27)),ck*(0.10+0.55*blush));
  s.a=mix(s.a,lin(vec3(0.80,0.42,0.30)),exp(-dot(q.xy-vec2(0.0,-0.13),q.xy-vec2(0.0,-0.13))*190.0)*front*0.28);
  s.a=mix(s.a,s.a*vec3(1.06,0.82,0.76),smoothstep(0.52,0.62,abs(q.x))*0.6);
  if(front<=0.0) return;
  float side=sign(q.x); vec2 e=vec2(abs(q.x)-E.x,q.y-E.y); e.y-=e.x*0.10; float open=q.x>0.0?openL:openR;
  float u=clamp(e.x/E.z,-1.0,1.0); float arc=sqrt(max(1.0-u*u*mix(1.0,0.86,step(0.0,e.x)),0.0));
  float shut=mix(-0.30,0.34,smoothstep(0.15,0.8,squint)); float lid=E.w*shut*arc-E.w*0.12*(1.0-smoothstep(0.15,0.8,squint));
  float up=mix(lid,E.w*arc*(1.0+0.10*max(open-1.0,0.0)*4.0),clamp(open,0.0,1.15));
  float lo=mix(-E.w*0.86*arc,E.w*0.12*arc-E.w*0.30,squint*0.75); lo=min(mix(up,lo,smoothstep(0.0,0.30,open)),up);
  float inX=abs(e.x)-E.z; float dEye=max(max(e.y-up,lo-e.y),inX);
  // soft hollow round the eye
  float hol=exp(-max(length(e/vec2(E.z*1.15,E.w*1.15))-0.75,0.0)*6.0); s.a*=mix(vec3(1.0),vec3(0.80,0.70,0.66),hol*0.55);
  float in1=cov(dEye)*front;
  if(in1>0.0){
    vec2 g=e-vec2(side*gaze.x*0.052,gaze.y*0.045+0.016); float r=length(g*vec2(1.0,0.96)); float R=0.109;
    vec3 white=lin(vec3(0.965,0.955,0.95)); float shadeTop=smoothstep(-0.02,0.075,up-e.y); white*=mix(vec3(0.42,0.38,0.44),vec3(1.0),shadeTop);
    white*=mix(1.0,0.72,smoothstep(0.55,1.0,abs(u)));
    float k=r/R; float ang=atan(g.y,g.x);
    float fib=noise(vec2(ang*9.0,k*2.2))*0.6+noise(vec2(ang*23.0,k*3.0))*0.4;
    vec3 iris=mix(lin(uPaint[9].rgb),lin(uPaint[10].rgb),smoothstep(0.35,0.75,k)*(0.55+0.75*fib));
    iris+=lin(min(uPaint[10].rgb*1.25+0.03,vec3(1.0)))*smoothstep(0.25,-0.9,g.y/R)*smoothstep(0.35,0.7,k)*0.42; // light gathered at the bottom
    iris*=mix(1.0,0.16,smoothstep(0.80,1.0,k)); iris*=mix(vec3(0.35),vec3(1.0),shadeTop*0.7+0.3);
    float pr=0.44*pupil; iris=mix(iris,vec3(0.004,0.003,0.004),cov(r-R*pr));
    if(heartEyes>0.01){float hd=heart(g/R*0.62+vec2(0.0,0.42)); iris=mix(iris,mix(lin(vec3(0.95,0.12,0.25)),lin(vec3(1.0,0.45,0.5)),smoothstep(0.4,-0.6,g.y/R)),cov(hd)*heartEyes);}
    vec3 eye=mix(white,iris,cov(r-R));
    // light in the eyes
    float c1=cov(length((e-vec2(-side*0.036+gaze.x*side*0.030,0.052+gaze.y*0.022))*vec2(1.0,0.9))-0.0265); float c2=cov(length(e-vec2(side*0.042+gaze.x*side*0.030,-0.046+gaze.y*0.02))-0.0125);
    s.a=mix(s.a,eye,in1); s.e+=in1*vec3(1.0,0.99,0.97)*(c1*1.5+c2*0.7)*smoothstep(0.1,0.5,open); s.rough=mix(s.rough,0.12,in1); s.skin*=1.0-in1; s.coat=max(s.coat,in1*0.7);
    s.n=normalize(mix(s.n,normalize(s.n+vec3(side*e.x*2.2,e.y*2.2,0.0)),in1));
  }
  // lash line, its little wing, and the fold of the lid
  float th=(0.62+0.38*uGeo[2].w)*mix(0.0075,0.017,smoothstep(-1.0,0.6,u))*mix(1.0,0.75,squint); float wing=smoothstep(0.0,1.0,(e.x-E.z*0.80)/(E.z*0.42))*clamp(uGeo[2].w-0.6,0.0,1.0);
  float lashY=up+0.004+wing*0.030; float dl=max(abs(e.y-lashY)-th*(1.0-wing*0.75),abs(e.x)-E.z*mix(1.0,1.0+0.16*clamp(uGeo[2].w-0.6,0.0,1.0),step(0.0,e.x)));
  s.a=mix(s.a,lin(vec3(0.07,0.045,0.04)),cov(dl)*front); 
  float fold=up+0.030+0.010*(1.0-u*u); float df=max(abs(e.y-fold)-0.0035,abs(e.x+0.005)-E.z*0.86); s.a*=mix(vec3(1.0),vec3(0.62,0.50,0.46),cov(df)*front*0.75*smoothstep(0.2,0.7,open));
  float ll=max(abs(e.y-lo+0.002)-0.0028,abs(e.x-0.02)-E.z*0.62); s.a*=mix(vec3(1.0),vec3(0.55,0.42,0.38),cov(ll)*front*0.8*(1.0-squint*0.6));
  // brows
  float br=q.x>0.0?browUp.x:browUp.y; vec2 b=vec2(abs(q.x)-E.x-0.004,q.y-(uGeo[2].z+br*0.075)); float an=browTilt*0.42-0.05; b=mat2(cos(an),sin(an),-sin(an),cos(an))*b;
  float bu=b.x/0.148; float bc=0.022*(1.0-bu*bu)+0.010*br*(1.0-bu*bu); float bt=uGeo[3].x*mix(0.030,0.010,smoothstep(-0.7,1.0,bu))*smoothstep(-1.08,-0.72,bu);
  float hairs=noise(vec2(b.x*120.0+b.y*130.0,b.y*20.0)); float db=max(abs(b.y-bc)-bt+hairs*0.0022,abs(b.x)-0.150); s.a=mix(s.a,lin(uPaint[2].rgb)*(0.8+0.7*hairs),smoothstep(0.004,-0.004,db)*front*0.94); s.rough=mix(s.rough,0.6,cov(db)*front);
  // mouth
  vec2 m=vec2(q.x,q.y-M.x+mOpen*0.012); float mw=M.y*(1.0+0.34*mWide+0.22*max(smile,0.0)-0.46*mRound); float mu=m.x/mw; float mm=clamp(1.0-mu*mu,0.0,1.0);
  float bow=smile*0.055*(mu*mu-0.35); float top=bow+mOpen*0.030*sqrt(mm)+0.002; float bot=bow-mOpen*(0.135+0.03*mRound)*pow(mm,mix(0.5,0.42,mRound))-0.002;
  float dm=max(max(m.y-top,bot-m.y),abs(m.x)-mw); float mi=cov(dm)*front; 
  float lipsh=exp(-pow((m.y-bot+0.030)/0.022,2.0))*mm*front; s.a=mix(s.a,s.a*vec3(1.02,0.80,0.76),lipsh*0.45); float lp=max(max(m.y-top-0.016*(1.0-0.55*exp(-mu*mu*60.0))*mm,bot-0.024*mm-m.y),abs(m.x)-mw*0.98); s.a=mix(s.a,lin(uPaint[11].rgb),smoothstep(0.006,-0.006,lp)*front*uGeo[3].y); s.rough=mix(s.rough,0.36,lipsh*0.5);
  if(mi>0.0){
    vec3 mc=mix(lin(vec3(0.20,0.04,0.045)),lin(vec3(0.42,0.10,0.09)),smoothstep(top,bot,m.y)); float tg=length((m-vec2(0.0,bot-0.012))*vec2(0.62,1.0))-0.068*smoothstep(0.1,0.6,mOpen); mc=mix(mc,lin(vec3(0.86,0.36,0.34)),cov(tg));
    float tt=top-m.y-0.036*smoothstep(0.08,0.35,mOpen)*(1.0-0.6*mRound); float tm=cov(tt)*step(0.08,mOpen)*smoothstep(1.0,0.86,abs(mu)); mc=mix(mc,lin(vec3(0.97,0.96,0.93)),tm);
    s.a=mix(s.a,mc,mi); s.skin*=1.0-mi; s.rough=mix(s.rough,0.3,mi); s.aoK=mix(1.0,0.55+0.45*tm,mi*smoothstep(0.02,0.3,mOpen));
  }
  float edge=max(abs(m.y-mix(bow,top,step(0.05,mOpen)))-0.0052*(0.55+0.45*mm),abs(m.x)-mw*1.04); s.a=mix(s.a,lin(vec3(0.36,0.13,0.10)),cov(edge)*front*0.85);
  float dim=length((vec2(abs(m.x)-mw*1.07,m.y-bow-smile*0.012))/vec2(0.012,0.022)); s.a*=mix(vec3(1.0),vec3(0.72,0.55,0.5),smoothstep(1.4,0.2,dim)*front*max(smile,0.0)*0.8);
}
void main(){
  vec3 v=normalize(uEye.xyz-vPos); vec3 n=normalize(vNor); vec4 pa=uPaint[vStuff]; vec4 mk=uMake[vStuff];
  vec3 q=vBind-uGeo[0].xyz; float ao=vAo;
  // the head's own shadow on what is below it
  if(vStuff!=0&&vStuff!=2){vec3 d=uOcc[0].xyz-vPos;float l=length(d);float k=clamp(uOcc[0].w/l,0.0,1.0);ao*=1.0-0.55*k*k*clamp(dot(n,d/l)*0.7+0.3,0.0,1.0)*step(vPos.y,uOcc[0].y);}
  S s; s.a=lin(pa.rgb); s.rough=pa.a; s.metal=mk.x; s.coat=mk.y; s.sheen=mk.z; s.e=vec3(0.0); s.n=n; s.skin=vStuff<=1?1.0:0.0; s.aoK=1.0;
    if(vStuff==0) face(s,q);
    if(vStuff==2){ // hair: fine strands, and the light that runs across them
      vec3 h=vBind*vec3(1.0,0.35,1.0); float st=noise(vec2(q.x*46.0+q.y*20.0+q.z*9.0,q.y*2.5+q.z*2.0))*0.55+noise(vec2(q.x*104.0+q.y*44.0+q.z*20.0,q.y*4.0))*0.45; s.a*=0.72+0.56*st; s.n=normalize(n+vec3(st-0.5,0.0,0.5-st)*0.16); 
      vec3 T=normalize(cross(n,vec3(0.25,0.1,1.0))); vec3 H=normalize(normalize(vec3(-0.48,0.72,0.72))+v); float th=dot(normalize(T+n*(0.12+0.25*(st-0.5))),H); s.e+=lin(vec3(0.42,0.36,0.44))*pow(sqrt(max(1.0-th*th,0.0)),38.0)*0.55*ao*(0.5+st)*max(dot(n,normalize(vec3(-0.48,0.72,0.72)))+0.35,0.0); s.sheen=0.35; }
    if(vStuff==3){ float weave=noise(vBind.xy*140.0)*0.12+0.94; s.a*=weave; float seam=max(abs(abs(vBind.x)-0.0)-0.0028,0.0); if(vBindN.z>0.3&&vBind.y<1.60) s.a*=mix(0.55,1.0,smoothstep(0.0,0.004,abs(vBind.x-0.045)-0.0015)); }
  if(mk.w>0.0){ vec3 g=lin(pa.rgb); float nv=max(dot(n,v),0.0); s.e+=mix(g,vec3(1.0),0.55*nv)*mk.w*(0.75+1.5*level+0.18*sin(uNow.x*2.1)); s.a*=0.2; }
  vec3 c=screen(tone(shade(s,v,ao*s.aoK)));
  o=vec4(c,1.0);
}"""

    /** One sheet behind or before the character: the soft shadow at its feet and the rings of light that tell what it's doing. */
    const val SHEET_V = """#version 300 es
precision highp float; uniform mat4 uCam; uniform vec4 uSpot; uniform vec4 uKind; out vec2 vP;
void main(){ vec2 p=vec2(float(gl_VertexID&1),float(gl_VertexID>>1))*2.0-1.0; vP=p; vec3 w=uSpot.xyz+(uKind.x<0.5?vec3(p.x,0.0,-p.y)*uSpot.w*vec3(1.0,1.0,0.62):vec3(p*uSpot.w,0.0)); gl_Position=uCam*vec4(w,1.0); }"""

    const val SHEET_F = """#version 300 es
precision highp float; in vec2 vP; uniform vec4 uKind; uniform vec4 uGlow[2]; uniform vec4 uState; uniform vec4 uNow; out vec4 o;
// uKind: 0 floor, 1 aura; uState: listening, thinking, speaking, loudness
float hash(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
void main(){ float r=length(vP); float t=uNow.x; vec3 c=vec3(0.0); float a=0.0;
  if(uKind.x<0.5){ float s=smoothstep(1.0,0.0,r); a=s*s*uKind.y; c=uGlow[0].rgb*uKind.z*exp(-pow((r-0.55)*7.0,2.0))*0.9;
    for(int k=0;k<3;k++){ float p=fract(t*0.55+float(k)/3.0); c+=uGlow[0].rgb*uState.x*(1.0-p)*smoothstep(0.035,0.0,abs(r-0.25-p*0.7))*(0.35+0.9*uState.w); } }
  else { float an=atan(vP.y,vP.x);
    float ringR=0.80; float w=0.011; float tick=smoothstep(0.35,0.5,abs(fract(an*9.5493+t*1.2)-0.5)*1.0);
    float th=uState.y; float arc=smoothstep(0.0,1.0,fract((an+t*3.4)/6.2831853)); float arc2=smoothstep(0.55,1.0,fract((-an+t*2.1)/6.2831853));
    float g1=smoothstep(w,0.0,abs(r-ringR)), g2=smoothstep(w*0.8,0.0,abs(r-ringR*0.90)), g3=smoothstep(0.028,0.0,abs(r-ringR*1.09));
    c+=uGlow[0].rgb*th*(g1*arc*1.3+g3*tick*0.35)+uGlow[1].rgb*th*g2*arc2*1.1;
    float wave=0.80+0.05*uState.w*sin(an*14.0+t*11.0)*uState.x; c+=uGlow[0].rgb*uState.x*(smoothstep(w*1.1,0.0,abs(r-wave))*0.9+exp(-pow((r-wave)*13.0,2.0))*0.25*(0.3+uState.w));
    for(int k=0;k<5;k++){ float q=float(k); float aa=t*(1.1+0.17*q)+q*1.2566; vec2 p=vec2(cos(aa),sin(aa))*ringR*(1.0+0.05*sin(t*2.0+q)); float d=length(vP-p); c+=mix(uGlow[1].rgb,vec3(1.0),0.4)*th*(smoothstep(0.022,0.004,d)*1.2+exp(-d*d*900.0)*0.4); }
    float fade=smoothstep(1.0,0.93,r); c*=fade; }
  float l=max(c.r,max(c.g,c.b)); float al=max(a,clamp(l,0.0,1.0)); o=vec4(min(c,vec3(al)),al); }"""
}
