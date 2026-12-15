// Original vector artwork for Alarmoment. Regenerate with Node and @resvg/resvg-js.
// Assets are bundled in the APK. No rendering service or network request at runtime.
const {writeFileSync, mkdirSync} = require('node:fs')
const {Resvg} = require('@resvg/resvg-js')
const resources='app/src/main/res'
const art='docs/artwork'
mkdirSync(art, {recursive:true})
const write=(file,data)=>writeFileSync(file, data)
function render(file,svg,width) {
  write(file, new Resvg(svg,{fitTo:{mode:'width',value:width}}).render().asPng())
}
const ink='#201F4C', peach='#FFB587', yellow='#FFE6A6', ivory='#FFF8ED', violet='#C6B8FF'
const svg=(w,h,body)=>`<svg xmlns="http://www.w3.org/2000/svg" width="${w}" height="${h}" viewBox="0 0 ${w} ${h}">${body}</svg>\n`
// Under the adaptive mask the wide stroke remains visible at launcher sizes.
// The hands form a check. The four-pointed star occupies a deliberate break in the dial.
const paths=[
  ['M76 53 A22.2 22.2 0 1 1 53.5 33.8',ivory,6.9],
  ['M43.6 55 L52 63.4 L64 48.8',peach,6.5],
  ['M70 22 C71.6 31.5 73.5 33.4 82.8 35 C73.5 36.6 71.6 38.5 70 48 C68.4 38.5 66.5 36.6 57.2 35 C66.5 33.4 68.4 31.5 70 22 Z',yellow,0],
]
function glyph(color) {
  return paths.map(([path,fill,stroke])=>stroke
    ? `<path d="${path}" stroke="${color||fill}" stroke-width="${stroke}" stroke-linecap="round" stroke-linejoin="round" fill="none"/>`
    : `<path d="${path}" fill="${color||fill}"/>`).join('\n')
}
function android(name, mono, tight) {
  const viewport=tight?66:108
  write(`${resources}/drawable/${name}.xml`,`<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="${tight?32:108}dp" android:height="${tight?32:108}dp"
    android:viewportWidth="${viewport}" android:viewportHeight="${viewport}">
    <group android:translateX="${tight?-21:0}" android:translateY="${tight?-21:0}">
${paths.map(([path,fill,stroke])=>`        <path android:pathData="${path}" ${stroke
    ? `android:strokeColor="${mono?'#FFFFFF':fill}" android:strokeWidth="${stroke}" android:strokeLineCap="round" android:strokeLineJoin="round" android:fillColor="@android:color/transparent"`
    : `android:fillColor="${mono?'#FFFFFF':fill}"`}/>`).join('\n')}
    </group>
</vector>\n`)
}
android('bridge_mark',false,false)
android('bridge_mono',true,false)
android('notice',true,true)
android('alarmoment',false,true)
write(`${resources}/drawable/bridge.xml`,`<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <gradient android:startColor="#393377" android:endColor="#181837" android:angle="270" />
</shape>\n`)
const icon=svg(80,80,`<defs><linearGradient id="i" x2="0" y2="1"><stop stop-color="#393377"/><stop offset="1" stop-color="#181837"/></linearGradient></defs>
<rect width="80" height="80" fill="url(#i)"/><g transform="translate(-14,-13)">${glyph()}</g>`)
write(`${art}/icon.svg`,icon)
render(`${art}/icon.png`,icon,512)

// A sunrise that can sit flush against a dark surface. No text baked into the illustration.
let seed=2748
const rand=()=>((seed=Math.imul(1664525,seed)+1013904223>>>0)/4294967296)
const num=n=>Math.round(n*10)/10
const grad=(name,stops,radial=false)=>`<${radial?'radial':'linear'}Gradient id="${name}" ${radial?'':'x2="0" y2="1"'}>${stops.map(([offset,color,opacity=1])=>`<stop offset="${offset}" stop-color="${color}" stop-opacity="${opacity}"/>`).join('')}</${radial?'radial':'linear'}Gradient>`
const path=(d,c)=>`<path d="${d}" fill="${c}"/>`
const star=(x,y,r,c)=>`<path transform="translate(${x} ${y}) scale(${r})" d="M0 -1 Q.11 -.12 .86 0 Q.11 .12 0 1 Q-.11 .12 -.86 0 Q-.11 -.12 0 -1" fill="${c}"/>`
const linear=(n,c)=>grad(n,c.map((f,i)=>[i/(c.length-1),f]))
let scenery=`<defs>
${grad('sky',[[0,ink],[.22,'#3E377E'],[.43,'#8561AB'],[.64,'#EE93A2'],[.8,'#FFCE9A'],[1,'#FFCB96']])}
${grad('glow',[[0,'#FFEDB0'],[.29,'#FFB577',.95],[.62,'#FF8990',.46],[1,'#FD86A7',0]],true)}
${linear('sun',['#FFFFDA','#FFE3A2','#FFA565'])}
${linear('lake',['#FBAD93','#AE79B5','#565797','#2D316B'])}
${linear('front',['#313064','#171D42'])}
</defs>
<rect width="1440" height="448" fill="url(#sky)"/>
<ellipse cx="1010" cy="298" rx="600" ry="287" fill="url(#glow)"/>
`
for(let i=0;i<77;i++)scenery+=`<circle cx="${num(rand()*1440)}" cy="${num(9+rand()*169)}" r="${num(.8+rand()*1.7)}" fill="#FBEFFF" opacity="${num(rand()*.55+.31)}"/>`
for(const s of [[104,74,11],[415,135,7],[640,39,11],[836,88,6],[1258,101,12],[1324,47,5],[493,65,4]])scenery+=star(...s,ivory)
scenery+='<circle cx="1010" cy="265" r="128" fill="url(#sun)"/>'
scenery+=path('M0 151 Q148 157 309 184 Q151 174 0 177 Z M690 205 Q881 185 966 190 Q815 217 690 205 Z M1069 166 Q1284 134 1440 139 L1440 153 Z M82 114 Q176 116 196 127 Z','#FFD4CA66')
scenery+=path('M0 222 L227 174 L361 223 L460 207 L650 259 L728 227 L851 270 L938 264 L1032 284 L1195 246 L1440 190 V368 H0 Z','#B26791')
scenery+=path('M0 183 L145 215 L296 179 L492 269 L590 247 L758 304 L927 308 L1045 291 L1159 244 L1202 251 L1406 143 L1440 152 V360 H0 Z','#7E5698')
scenery+=path('M0 181 Q188 247 378 271 T681 306 L979 316 L1258 276 L1440 216 V339 H0 Z','#594889')
scenery+='<rect y="318" width="1440" height="130" fill="url(#lake)"/>'
for(let i=0;i<95;i++){
 const y=rand()*127
 const x=1010+(rand()-.5)*(310-y*1.28), w=13+rand()*104
 scenery+=`<rect x="${num(x-w/2)}" y="${num(y+318)}" width="${num(w)}" height="${num(rand()*3+.5)}" rx="2" fill="#FFEEB3" opacity="${num(.9-y/174)}"/>`
}
function tree(x,y,h,c) {
 return `<path transform="translate(${num(x)} ${num(y)}) scale(${num(h/100)})" fill="${c}" d="M-3 0 V-13 L-24 -10 L-12 -33 L-20 -30 L-9 -52 L-15 -49 L-6 -73 L-10 -71 L0 -100 L10 -71 L6 -73 L15 -49 L9 -52 L20 -30 L12 -33 L24 -10 L3 -13 V0 Z"/>`
}
for(const [sx,sy,ex,ey,numTrees,scale,c] of [[-5,218,908,339,270,1.1,'#403976'],[1440,226,1089,342,116,1,'#503D79'],[1441,288,1160,414,88,1.5,'#302F64'],[-5,281,712,423,130,2.3,'#29285C']]){
 const x=t=>sx+t*(ex-sx), y=t=>sy+(ey-sy)*t+Math.sin(Math.PI*t*2.5)*8
 let d='M'+sx+' '+sy
 for(let i=0;i<=numTrees;i++){
  const t=i/numTrees
  d+=' L'+num(x(t))+' '+num(y(t))
  scenery+=tree(x(t),y(t)+4,10+(1-t)*scale*(19+rand()*44),c)
 }
 scenery+=path(d+' L'+sx+' '+num(y(1)+6)+'Z',c)
}
scenery+=path('M0 298 Q95 327 282 369 Q431 398 588 416 L831 448 H0 Z M1440 327 Q1380 337 1308 369 L1124 448 H1440 Z','url(#front)')
for(const v of [[38,343,249],[127,353,181],[207,385,225],[278,401,142],[337,420,86],[1340,393,174],[1401,373,262],[1264,431,99]])scenery+=tree(...v,'#1E204A')
scenery+='<g stroke="#3A2A5B" stroke-width="5" stroke-linecap="round" fill="none"><path d="M537 165 Q555 161 569 179 Q578 156 600 153 M626 134 Q640 132 650 144 Q659 126 672 126 M694 160 Q706 158 713 167 Q723 153 733 153"/></g>'
const landscape=svg(1440,448,scenery)
write(`${art}/sunrise.svg`,landscape)
render(`${resources}/drawable-nodpi/sunrise.png`,landscape,1440)

// The deployment context is the server directory alone.
mkdirSync('server/site',{recursive:true})
write('server/site/icon.svg', icon)
render('server/site/sunrise.png',landscape,1080)

// A custom clock face at dawn, kept clear of Play's edge and corner crops.
// Draw the numerals as paths for identical rendering on every build machine.
const {execFileSync} = require('node:child_process')
const rings = [554, 661].map(x => '<rect x="'+(x-39)+'" y="91" width="78" height="125" rx="39"/>').join('')
const face = '<g fill="none" stroke="'+ivory+'" stroke-width="21" stroke-linecap="round" stroke-linejoin="round"><path d="M324 92H406C406 122 359 149 351 216"/>'+rings+'</g>' +
  '<g fill="'+peach+'"><circle cx="462" cy="131" r="12"/><circle cx="462" cy="177" r="12"/></g>'
let sky = '<rect width="1024" height="500" fill="'+ink+'"/>'
for(let i=0;i<84;i++) {
  const x=rand()*1024, y=rand()*181
  if(x>296 && x<733 && y>52) continue
  sky+='<circle cx="'+num(x)+'" cy="'+num(y)+'" r="'+num(rand()*1.35+.45)+'" fill="'+violet+'" opacity="'+num(rand()*.65+.15)+'"/>'
}
const stars=[[803,127,16],[749,62,6],[185,187,9],[254,84,14],[154,56,5],[920,188,5]]
const dawn=scenery.replace(star(493,65,4,ivory),'').replace(star(640,39,11,ivory),'')
const banner=svg(1024,500,sky+'<g transform="translate(0 181.43) scale(.71111112)">'+dawn+'</g>'+stars.map(args=>star(...args,yellow)).join('')+face)
const bytes=new Resvg(banner).render().asPng()
const rgb=execFileSync('magick',['png:-','-strip','-alpha','off','PNG24:-'],{input:bytes})
write(art+'/feature.png',rgb)
