import * as T from 'three';

// All art coordinates refer to the original 1600 × 900 layout. The stage
// looks down -Z. Placing an anchor at a given depth preserves its framing
// at the centre of the camera track, then the camera supplies the parallax.
const F=1500, W=1600, H=900;
const id=name=>document.getElementById(name);
function place(obj,x,y,z,scale=1) {
  obj.position.set((x-W/2)*z/F,(H/2-y)*z/F,-z);
  obj.scale.setScalar(scale*z/F);
}
const vertex=`
  varying vec2 v;
  varying float distanceToEye;
  void main(){
    v=uv;
    vec4 p=modelViewMatrix * vec4(position,1.);
    distanceToEye=-p.z;
    gl_Position=projectionMatrix*p;
  }`;

// Use filtered mip levels rather than a full-resolution blur pass. The
// signed distance in reciprocal depth distinguishes focus from draw order.
function scenery(map,w,h,cx,cy,order) {
  const mat=new T.ShaderMaterial({
    uniforms:{art:{value:map},focus:{value:0},aperture:{value:0},shadow:{value:0}},
    vertexShader:vertex,
    fragmentShader:`
      varying vec2 v;
      varying float distanceToEye;
      uniform sampler2D art;
      uniform float focus,aperture,shadow;
      void main(){
        float radius=abs(1./distanceToEye-focus)*aperture;
        vec2 dims=vec2(textureSize(art,0));
        vec2 dp=fwidth(v)*dims;
        float lod=log2(max(max(dp.x,dp.y),1.+radius));
        vec4 c=textureLod(art,v,lod);
        if(radius>1.){
          vec2 s=radius*.63/dims;
          vec4 around=textureLod(art,v+s,lod)+textureLod(art,v-s,lod)
            +textureLod(art,v+vec2(s.x,-s.y),lod)+textureLod(art,v+vec2(-s.x,s.y),lod);
          c=mix(c,around*.25,.75*smoothstep(1.,3.,radius));
        }
        vec2 dv=(v-vec2(.235,.793))*vec2(10.,17.);
        c.rgb*=1.-shadow*exp(-dot(dv,dv));
        gl_FragColor=c;
      }`,
    transparent:order>0,depthWrite:order===0,premultipliedAlpha:true
  });
  const mesh=new T.Mesh(new T.PlaneGeometry(w,h).translate(w/2-cx,cy-h/2,0),mat);
  mesh.renderOrder=order;
  return mesh;
}

export function model(wings) {
  const body=new T.Group(), joints=[];
  const shell=new T.MeshPhongMaterial({color:0x13233a,specular:0x56899f,shininess:25});
  const oval=new T.SphereGeometry(1,16,12);
  function part(x,y,z,a,b,c) {
    const mesh=new T.Mesh(oval,shell);
    mesh.position.set(x,y,z); mesh.scale.set(a,b,c);
    body.add(mesh);
  }
  part(0,29,3,9,9,8);
  part(0,7,2,11,22,10);
  part(0,-34,0,6,39,5);
  for(const s of [-1,1]) {
    const path=new T.QuadraticBezierCurve3(new T.Vector3(3*s,32,2),
      new T.Vector3(11*s,64,12),new T.Vector3(29*s,79,6));
    body.add(new T.Mesh(new T.TubeGeometry(path,12,1.3,6,false),shell));
    part(s*29,79,6,3,3,3);
    for(let i=0;i<3;i++){
      const leg=new T.QuadraticBezierCurve3(new T.Vector3(4*s,12-10*i,0),
        new T.Vector3(24*s,26-19*i,-3),new T.Vector3(30*s,32-29*i,-18));
      body.add(new T.Mesh(new T.TubeGeometry(leg,6,1,4,false),shell));
    }
  }
  for(const [i,image] of [wings.rear,wings.front].entries()) {
    const texture=new T.CanvasTexture(image);
    const geo=new T.PlaneGeometry(220,310,22,25).translate(106,11,0);
    // Camber along the span and a curled trailing edge, in local units.
    const pos=geo.attributes.position;
    for(let j=0;j<pos.count;j++) {
      const r=pos.getX(j)/205;
      pos.setZ(j,20*Math.sin(r*Math.PI)-r*r*(10+.12*pos.getY(j)));
    }
    geo.computeVertexNormals();
    const mat=new T.ShaderMaterial({
      // Draw the front wing over the rear wing at the joint. Writing their
      // intersecting curved surfaces into the depth buffer cuts a dark seam.
      uniforms:{pattern:{value:texture}},side:T.DoubleSide,transparent:true,depthWrite:false,forceSinglePass:true,
      vertexShader:`
        varying vec2 v;
        varying vec3 n,e;
        void main(){
          v=uv;
          vec4 p=modelViewMatrix*vec4(position,1.);
          n=normalMatrix*normal;
          e=-p.xyz;
          gl_Position=projectionMatrix*p;
        }`,
      fragmentShader:`
        uniform sampler2D pattern;
        varying vec2 v;
        varying vec3 n,e;
        void main(){
          vec4 c=texture2D(pattern,v);
          if(c.a<.08) discard;
          float f=abs(dot(normalize(n),normalize(e)));
          float blue=smoothstep(.1,.55,c.b-c.r);
          float shift=smoothstep(.1,.8,1.-f);
          vec3 indigo=vec3(.43,.20,1.);
          c.rgb=mix(c.rgb,indigo,shift*blue*.82);
          float sheen=pow(max(0.,1.-abs(f-.84)),18.)*blue;
          c.rgb+=vec3(.12,.26,.18)*sheen;
          gl_FragColor=c;
        }`
    });
    for(const s of [-1,1]) {
      const wing=new T.Mesh(geo,mat);
      wing.scale.x=s;
      wing.position.set(s*4,0,i*4);
      wing.renderOrder=3+i;
      body.add(wing);
      joints.push({wing,s,lag:i===0 ? -.37 : 0});
    }
  }
  body.pose=(phase,bank,rest)=>{
    for (const {wing,s,lag} of joints) {
      const beat=Math.sin(phase+lag);
      const angle=T.MathUtils.lerp(.43+.56*beat,.82+.14*beat,rest);
      wing.rotation.y=-s*angle;
    }
    body.rotation.set(-.24-.28*rest,bank*(1-rest),.19-.32*(1-rest)*Math.cos(bank*2+phase*.07), 'ZXY');
  };
  return body;
}

// Native HTML-in-Canvas: let WebView rasterize the letter spans and upload
// their drawable parent directly to WebGL via Three's HTMLTexture.
function lettering(canvas,scene,refresh) {
  const source=document.createElement('div');
  source.className='word';
  source.setAttribute('drawable','');
  source.setAttribute('lang','en');
  canvas.appendChild(source);
  const heading=document.querySelector('h1'), toggle=id('ink');
  const texture=new T.HTMLTexture(source);
  const progress={value:1};
  const geometry=new T.PlaneGeometry(820,250,48,2);
  const material=new T.ShaderMaterial({
    uniforms:{ink:{value:texture},progress},transparent:true,depthTest:false,depthWrite:false,
    vertexShader:`
      varying vec2 v;
      uniform float progress;
      void main() {
        v=uv;
        vec3 p=position;
        float curl=sin(progress*3.141593);
        p.z+=curl*(sin(uv.x*6.-progress*5.)*32.+(uv.x-.5)*64.);
        gl_Position=projectionMatrix*modelViewMatrix*vec4(p,1.);
      }`,
    fragmentShader:`
      varying vec2 v;
      uniform sampler2D ink;
      uniform float progress;
      void main(){
        vec4 c=texture2D(ink,v);
        float sweep=1.-smoothstep(0.,.085,abs(v.x+.06*v.y-progress*1.3+.12));
        c.rgb=mix(c.rgb,vec3(1.,.75,.18),.85*sweep);
        gl_FragColor=c;
      }`
  });
  const mesh=new T.Mesh(geometry,material);
  mesh.renderOrder=10;
  mesh.visible=false;
  scene.add(mesh);
  let active=true, ready=false, watchdog, letters=[], copies=[];
  function visibility() {
    mesh.visible=active && ready;
    heading.style.opacity=mesh.visible ? '0' : '1';
    toggle.setAttribute('aria-pressed',String(active));
  }
  function disable(){
    clearTimeout(watchdog);
    active=false;
    toggle.disabled=true;
    visibility();
  }
  canvas.addEventListener('paint',()=>{
    if(!active || !source.childElementCount) return;
    clearTimeout(watchdog);
    ready=true;
    texture.needsUpdate=true;
    visibility();
    refresh();
  });
  toggle.onclick=()=>{
    active=!active;
    ready=false;
    visibility();
    if(!id('stage').classList.contains('frozen')) id('replay').click();
    else {
      if(active) canvas.requestPaint();
      refresh();
    }
  };
  return {
    disable,
    set(parts) {
      const spans=s=>Array.from(s,ch=>'<span>'+ch+'</span>').join('');
      heading.innerHTML=spans(parts[0])+'<em>'+spans(parts[1])+'</em>';
      heading.setAttribute('aria-label',parts.join(''));
      source.innerHTML=heading.innerHTML;
      letters=heading.querySelectorAll('span');
      copies=source.querySelectorAll('span');
      ready=false;
      visibility();
      clearTimeout(watchdog);
      if(active) watchdog=setTimeout(disable,2400);
    },
    draw(elapsed) {
      progress.value=Math.min(1,elapsed/1.65);
      for(let i=0;i<letters.length;i++) {
        const t=Math.min(1,Math.max(0,(elapsed-i*.067)/.61));
        const y=-36*Math.sin(t*Math.PI);
        const style='opacity:'+Math.min(1,t*3)+';transform:translate('+85*(1-t)**3+'px,'+y+'px) rotate('+15*(1-t)+'deg)';
        letters[i].style.cssText=style;
        copies[i].style.cssText=style;
      }
      if(active) canvas.requestPaint();
    },
    align(x){
      place(mesh,512,288,1000);
      mesh.position.x+=x;
    }
  };
}

export function create(stage,wings) {
  const canvas=document.createElement('canvas');
  canvas.id='world';
  canvas.setAttribute('aria-hidden','true');
  canvas.setAttribute('content','drawable');
  const params=new URLSearchParams(location.search);
  stage.dataset.engine='flat';
  if(params.has('flat')) return;
  const gl=canvas.getContext('webgl2',{alpha:false,antialias:false});
  if(!gl) return;
  const state={live:false,type:null};
  let renderer,failed=false;
  function fallback(reason) {
    if(failed) return;
    failed=true;
    console.warn('Three.js unavailable',reason);
    state.live=false;
    stage.dataset.engine='flat';
    state.type?.disable();
    canvas.remove();
    renderer?.dispose();
    stage.dispatchEvent(new Event('flat-render'));
  }
  try {
    renderer=new T.WebGLRenderer({canvas,context:gl,alpha:false,antialias:false});
    canvas.addEventListener('webglcontextlost',fallback);
    renderer.debug.onShaderError=()=>{throw Error('WebGL shader compilation failed')};
    const scene=new T.Scene();
    const camera=new T.PerspectiveCamera(T.MathUtils.radToDeg(2*Math.atan(H/(2*F))),W/H,50,9000);
    stage.insertBefore(canvas,stage.querySelector('header'));
    const light=new T.DirectionalLight(0xfff5da,2.8);
    light.position.set(-3,5,7);
    scene.add(light,new T.HemisphereLight(0xf0fbff,0xffd594,1.4));
    const bug=model(wings);
    scene.add(bug);
    const valleyMap=new T.Texture(id('valley')), flowerMap=new T.Texture(id('flowers'));
    flowerMap.premultiplyAlpha=true;
    const valley=scenery(valleyMap,1728,972,864,486,0);
    const flower=scenery(flowerMap,800,800*2/3,182,120,1);
    const edge=scenery(flowerMap,820,820*2/3,410,820/3,6);
    edge.rotation.z=.157;
    edge.material.side=T.DoubleSide;
    scene.add(valley,flower,edge);
    function render() {
      if(state.live) {
        try {renderer.render(scene,camera)} catch(e) {fallback(e)}
      }
    }
    function resize(){
      const physical=Math.round(stage.getBoundingClientRect().width*devicePixelRatio);
      const width=Math.min(params.has('native') ? 3840 : 1920,physical);
      renderer.setSize(width,Math.round(width*9/16),false);
      render();
    }
    resize();
    window.addEventListener('resize',resize);
    if(canvas.content==='drawable' && typeof gl.texElementSubImage2D==='function' &&
       typeof canvas.requestPaint==='function' && !params.has('dom')) {
      state.type=lettering(canvas,scene,()=>{
        if(stage.classList.contains('frozen')) render();
      });
    }
    state.draw=({pose,px,py,span,d,rest,wingPhase,time,depth})=>{
      const [x,y,zoom]=pose.camera, [fx,fy,size]=pose.flower;
      camera.position.x=-50*d;
      place(valley,800+x-484*(zoom-1),450+y-39*(zoom-1),7200,zoom);
      place(flower,fx,fy,1450,size);
      place(edge,-150,905,885);
      edge.scale.x*=-1;
      const z=T.MathUtils.lerp(1990/span,1390,rest);
      place(bug,px,py,z,span);
      bug.pose(wingPhase,.4*Math.sin(1.12*time)+.13*Math.sin(2.73*time),rest);
      const far=T.MathUtils.smoothstep(z,2800,6200);
      const focus=T.MathUtils.lerp(z,7200,far);
      for(const item of [valley,flower,edge]){
        const uniforms=item.material.uniforms;
        uniforms.focus.value=1/focus;
        uniforms.aperture.value=depth ? (item===valley ? 12500 : 24000) : 0;
      }
      flower.material.uniforms.shadow.value=.5*rest;
      state.type?.align(camera.position.x);
      render();
    };
    Promise.all([valleyMap,flowerMap].map(async map=>{
      if(map.image.decode) await map.image.decode();
      else if(!map.image.complete) await new Promise((resolve,reject)=>{
        map.image.addEventListener('load',resolve,{once:true});
        map.image.addEventListener('error',reject,{once:true});
      });
      map.needsUpdate=true;
    })).then(()=>{
      if(failed) return;
      state.live=true;
      stage.dataset.engine='three';
      stage.dispatchEvent(new Event('flat-render'));
    }).catch(fallback);
    return state;
  } catch(error) {
    fallback(error);
  }
}
