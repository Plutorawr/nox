// A small stand-in for Minecraft so the panel's effects can be seen live.
// Everything here is drawn from scratch: a 64x24x64 block world, traced in a shader.
const N = 64, H = 24;
const world = new Uint8Array(N * N * H);
const wrap = (v: number) => ((v % N) + N) % N;
const set = (x: number, y: number, z: number, b: number) => { world[wrap(x) + N * (y + H * wrap(z))] = b; };
export const block = (x: number, y: number, z: number) => (y < 0 ? 3 : y >= H ? 0 : world[wrap(x) + N * (y + H * wrap(z))]);

const K = (2 * Math.PI) / N;
const heightAt = (x: number, z: number) => {
  const wild = 8 + 2.6 * Math.sin(K * x * 2 + 1) * Math.cos(K * z) + 2.2 * Math.sin(K * (z * 3 + x)) + 1.2 * Math.cos(K * (x * 4 - z));
  const flat = Math.max(0, 1 - Math.hypot(x - 32, z - 29) / 12);
  return Math.round(wild * (1 - Math.min(1, flat * 2)) + 9 * Math.min(1, flat * 2));
};
const rnd = (() => { let s = 7; return () => (s = (s * 16807) % 2147483647) / 2147483647; })();

for (let x = 0; x < N; x++) for (let z = 0; z < N; z++) {
  const h = heightAt(x, z);
  for (let y = 0; y <= Math.max(h, 7); y++) set(x, y, z, y > h ? 7 : y === h ? (h <= 7 ? 6 : 1) : y > h - 3 ? 2 : 3);
}
for (let i = 0; i < 46; i++) {
  const x = Math.floor(rnd() * N), z = Math.floor(rnd() * N), h = heightAt(x, z);
  if (h < 8 || h > 13 || Math.hypot(x - 32, z - 28) < 8) continue;
  for (let a = -2; a <= 2; a++) for (let b = -2; b <= 2; b++) for (let c = 3; c <= 6; c++)
    if (Math.abs(a) + Math.abs(b) < (c > 4 ? 3 : 4)) set(x + a, h + c, z + b, 5);
  for (let y = 1; y <= 5; y++) set(x, h + y, z, 4);
}
// Training dummy to hit.
export const dummy = { x: 32, y: 10, z: 26 };
set(32, 10, 26, 8); set(32, 11, 26, 9);

const FRAG = `#version 300 es
precision highp float; precision highp usampler3D;
uniform usampler3D W; uniform vec2 R; uniform vec3 P; uniform vec2 A; uniform float F, T, D, storm, hit, fogK, oW, moonS, moonP, nite;
uniform vec4 fogC, skyC, hitC; uniform vec3 oC; uniform ivec3 tgt;
out vec4 o;
uint at(ivec3 c){ if(c.y<0) return 3u; if(c.y>=${H}) return 0u; return texelFetch(W, ivec3(c.x&63,c.y,c.z&63),0).r; }
float h3(vec3 p){ p=fract(p*.1031); p+=dot(p,p.zyx+31.32); return fract((p.x+p.y)*p.z); }
vec3 sun; float day, dusk;
vec3 horizon(vec3 d){
  vec3 c=mix(vec3(.05,.06,.13),vec3(.70,.82,.97),day);
  c=mix(c,vec3(1.,.52,.28),dusk*(.35+.6*max(0.,dot(normalize(d.xz+1e-4),normalize(sun.xz)))));
  c=mix(c,mix(skyC.rgb,vec3(1),.35)*(.2+.8*max(day,dusk)),skyC.a);
  return mix(c,vec3(.35,.38,.43)*(.2+.8*day),storm*.75);
}
vec3 sky(vec3 d){
  vec3 top=mix(vec3(.015,.02,.06),vec3(.36,.58,.98),day);
  top=mix(top,vec3(.32,.34,.62),dusk*.6);
  top=mix(top,skyC.rgb*(.18+.82*max(day,dusk)),skyC.a);
  top=mix(top,vec3(.25,.27,.31)*(.2+.8*day),storm*.8);
  vec3 c=mix(horizon(d),top,smoothstep(0.,.55,d.y));
  float clear=1.-storm;
  vec3 s=normalize(cross(vec3(0,1,0),sun)), u=cross(sun,s);
  if(dot(d,sun)>0. && max(abs(dot(d,s)),abs(dot(d,u)))<.055) c=mix(c,vec3(1.,.96,.8),clear);
  if(d.y>0.) c+=step(.9975,h3(floor(d*140.)))*(1.-day)*clear*.8;
  if(d.y>.03){ vec2 q=(P.xz+d.xz*(46.-P.y)/d.y+vec2(D*1.2,0))/7.; vec2 g=floor(q);
    float n=h3(vec3(floor(g/3.),2.))*.6+h3(vec3(g,5.))*.4;
    c=mix(c,mix(vec3(.12,.13,.2),vec3(1),max(day,dusk*.7)),step(.62,n)*.55*smoothstep(.03,.2,d.y)); }
  // The moon: 16x16 pixels, lit from the right as it fills.
  vec2 m=vec2(dot(d,s),dot(d,u))/moonS;
  if(dot(d,sun)<0. && max(abs(m.x),abs(m.y))<1.){
    vec2 g=floor((m*.5+.5)*16.); float cr=h3(vec3(floor(g/3.),7.)), gr=h3(vec3(g,3.));
    vec3 mc=vec3(.93,.91,.82)*(.93+.08*gr); if(cr>.66) mc*=.86; if(cr>.86) mc*=.9;
    float bow=floor(pow(abs(g.y-7.5)/7.5,2.)*2.5);
    float lit=step(16.-moonP*19.+bow, g.x);
    c=mix(c,mix(vec3(.10,.13,.25),mc,lit),clear*(1.-day));
  }
  return c;
}
float trace(vec3 p, vec3 d, int steps, out ivec3 c, out vec3 n, bool leaf){
  c=ivec3(floor(p)); vec3 inv=1./(abs(d)+1e-6); ivec3 s=ivec3(sign(d));
  vec3 t=(mix(fract(p),1.-fract(p),step(0.,d)))*inv; n=vec3(0); float k=0.;
  for(int i=0;i<steps;i++){
    if(t.x<t.y&&t.x<t.z){k=t.x;t.x+=inv.x;c.x+=s.x;n=vec3(-s.x,0,0);}
    else if(t.y<t.z){k=t.y;t.y+=inv.y;c.y+=s.y;n=vec3(0,-s.y,0);}
    else{k=t.z;t.z+=inv.z;c.z+=s.z;n=vec3(0,0,-s.z);}
    if(at(c)!=0u) return k;
    if(c.y>${H}&&s.y>0) return -1.;
  }
  return -1.;
}
vec3 tex(uint b, vec3 lp, vec3 n, ivec3 c){
  vec2 uv = n.y!=0.?lp.xz:n.x!=0.?lp.zy:lp.xy; vec2 t=floor(uv*16.);
  float r=h3(vec3(t,float(c.x*7+c.z*13+c.y*3)*.37));
  float v=.84+.32*r;
  if(b==1u){ if(n.y>0.) return vec3(.36,.60,.24)*v; if(n.y==0.&&t.y>12.-floor(r*2.5)) return vec3(.34,.56,.22)*v; return vec3(.47,.33,.21)*v; }
  if(b==2u) return vec3(.47,.33,.21)*v;
  if(b==3u) return vec3(.49)*(.85+.25*h3(vec3(floor(t/vec2(4.,2.)),1.)))*v;
  if(b==4u) return n.y!=0.?vec3(.62,.48,.3)*v:vec3(.36,.26,.16)*(.8+.4*h3(vec3(t.x,3.,1.)))*v;
  if(b==5u) return vec3(.22,.43,.16)*(.6+.8*r);
  if(b==6u) return vec3(.86,.80,.60)*(.93+.12*r);
  if(b==7u) return vec3(.16,.36,.68)*(.9+.2*h3(vec3(floor(t/vec2(4.,1.))+floor(D*3.),2.)));
  if(b==8u) return (abs(t.y-4.)<1.||abs(t.y-11.)<1.)?vec3(.55,.2,.16):vec3(.80,.64,.24)*(.8+.35*h3(vec3(t.x,t.y,2.)));
  float d=max(abs(t.x-7.5),abs(t.y-7.5));
  return (d<2.?vec3(.8,.25,.2):d<4.?vec3(.93,.9,.85):d<6.?vec3(.8,.25,.2):vec3(.86,.78,.6))*v;
}
void main(){
  vec2 q=(gl_FragCoord.xy*2.-R)/R.y*tan(F*.5);
  float a=(T-6.)/24.*6.28318; sun=normalize(vec3(.5*cos(a),sin(a),.85*cos(a)+.12));
  day=smoothstep(-.12,.3,sun.y); dusk=exp(-sun.y*sun.y*22.)*(1.-nite); day*=1.-nite;
  vec3 f=vec3(sin(A.x)*cos(A.y),sin(A.y),-cos(A.x)*cos(A.y)), r=vec3(cos(A.x),0,sin(A.x)), u=cross(r,f);
  vec3 d=normalize(f+q.x*r+q.y*u);
  ivec3 c; vec3 n; float k=trace(P,d,130,c,n,true);
  vec3 col=sky(d); float dist=k<0.?200.:k;
  if(k>0.){
    vec3 p=P+d*k, lp=fract(p-n*.001); uint b=at(c); vec3 t=tex(b,lp,n,c);
    vec3 L=day>.02?sun:-sun; float s=0.;
    if(dot(n,L)>0.){ ivec3 c2; vec3 n2; s=trace(p+n*.002,L,34,c2,n2,false)<0.?1.:0.; }
    float face=n.y>0.?1.:n.y<0.?.5:n.x!=0.?.68:.82;
    vec3 amb=mix(vec3(.13,.15,.27),vec3(.60,.64,.72),day)*(1.+nite*2.)+vec3(.20,.13,.12)*dusk;
    vec3 dir=mix(vec3(.10,.12,.2),mix(vec3(.55,.52,.44),vec3(.75,.42,.2),dusk),day)*(1.-storm);
    col=t*face*(amb+dir*s*1.1);
    if(b==7u) col=mix(col,sky(reflect(d,n)),.35);
    if(c.x==tgt.x&&c.z==tgt.z&&b>=8u) col=mix(col,hitC.rgb*(.4+.6*max(day,.3)),hit*hitC.a);
    if(c==tgt&&oW>0.){ vec3 e=min(lp,1.-lp); e+=abs(n)*9.; if(min(e.x,min(e.y,e.z))<oW*.011) col=mix(col,oC,.9); }
  }
  float fg=clamp((dist-mix(46.,3.,fogK))/mix(44.,34.,fogK),0.,1.);
  vec3 fc=mix(horizon(d),fogC.rgb*(.15+.85*max(day,dusk)),fogC.a);
  float sk=k<0.?mix(0.,smoothstep(.5,0.,d.y),max(fogC.a*.8,fogK)):fg;
  o=vec4(pow(mix(col,fc,sk),vec3(.95)),1);
}`;

export type View = {
  x: number; y: number; z: number; yaw: number; pitch: number; fov: number; time: number; clock: number; storm: number;
  fog: number; fogCol: number[]; skyCol: number[]; hit: number; hitCol: number[]; outline: number; outlineCol: number[]; target: number[];
  moon?: number; phase?: number; nite?: number;
};

export function createScene(opts = { dummy: true }) {
  if (!opts.dummy) {
    set(32, 10, 26, 0); set(32, 11, 26, 0);
    // Clear a gap in the trees so the moon can be seen from the launcher's camera.
    for (let x = -30; x < 60; x++) for (let z = -60; z < 30; z++) {
      const turn = Math.atan2(x + 0.5 - 32.5, 30.2 - z - 0.5) + 0.5;
      if (Math.abs(turn) < 0.27) for (let y = 7; y < H; y++) { const b = block(x, y, z); if (b === 4 || b === 5 || y > 10) set(x, y, z, 0); }
    }
  }
  const canvas = document.createElement("canvas");
  const gl = canvas.getContext("webgl2", { antialias: false, preserveDrawingBuffer: true })!;
  const prog = gl.createProgram()!;
  for (const [type, src] of [[gl.VERTEX_SHADER, "#version 300 es\nvoid main(){vec2 p=vec2(gl_VertexID==1?3.:-1.,gl_VertexID==2?3.:-1.);gl_Position=vec4(p,0,1);}"], [gl.FRAGMENT_SHADER, FRAG]] as const) {
    const s = gl.createShader(type)!;
    gl.shaderSource(s, src); gl.compileShader(s);
    if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) throw new Error(gl.getShaderInfoLog(s)!);
    gl.attachShader(prog, s);
  }
  gl.linkProgram(prog); gl.useProgram(prog);
  gl.bindTexture(gl.TEXTURE_3D, gl.createTexture());
  gl.pixelStorei(gl.UNPACK_ALIGNMENT, 1);
  gl.texImage3D(gl.TEXTURE_3D, 0, gl.R8UI, N, H, N, 0, gl.RED_INTEGER, gl.UNSIGNED_BYTE, world);
  gl.texParameteri(gl.TEXTURE_3D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
  gl.texParameteri(gl.TEXTURE_3D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
  const locs = new Map<string, WebGLUniformLocation | null>();
  const u = (n: string) => { if (!locs.has(n)) locs.set(n, gl.getUniformLocation(prog, n)); return locs.get(n)!; };

  return {
    canvas,
    resize(w = innerWidth, h = innerHeight) {
      const k = opts.dummy ? Math.min(1, 1000 / w) : 1;
      canvas.width = Math.round(w * k); canvas.height = Math.round(h * k);
      gl.viewport(0, 0, canvas.width, canvas.height);
    },
    draw(v: View) {
      gl.uniform2f(u("R"), canvas.width, canvas.height);
      gl.uniform3f(u("P"), v.x, v.y, v.z); gl.uniform2f(u("A"), v.yaw, v.pitch);
      gl.uniform1f(u("F"), (v.fov * Math.PI) / 180); gl.uniform1f(u("T"), v.time); gl.uniform1f(u("D"), v.clock);
      gl.uniform1f(u("storm"), v.storm); gl.uniform1f(u("fogK"), v.fog); gl.uniform1f(u("hit"), v.hit); gl.uniform1f(u("oW"), v.outline);
      gl.uniform4fv(u("fogC"), v.fogCol); gl.uniform4fv(u("skyC"), v.skyCol); gl.uniform4fv(u("hitC"), v.hitCol); gl.uniform3fv(u("oC"), v.outlineCol);
      gl.uniform1f(u("moonS"), v.moon ?? 0.04); gl.uniform1f(u("moonP"), v.phase ?? 1); gl.uniform1f(u("nite"), v.nite ?? 0);
      gl.uniform3iv(u("tgt"), v.target);
      gl.drawArrays(gl.TRIANGLES, 0, 3);
    },
  };
}

/** The block in the middle of the screen, up to 5 blocks away. */
export function lookedAt(v: { x: number; y: number; z: number; yaw: number; pitch: number }) {
  const dx = Math.sin(v.yaw) * Math.cos(v.pitch), dy = Math.sin(v.pitch), dz = -Math.cos(v.yaw) * Math.cos(v.pitch);
  for (let t = 0; t < 5; t += 0.02) {
    const c = [Math.floor(v.x + dx * t), Math.floor(v.y + dy * t), Math.floor(v.z + dz * t)];
    if (block(c[0], c[1], c[2])) return c;
  }
  return [0, -99, 0];
}
