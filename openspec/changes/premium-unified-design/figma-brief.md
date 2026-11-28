# Figma brief for screen agents (premium-unified-design)

Read first: `DESIGN.md` (repo root) and `openspec/changes/premium-unified-design/specs/<your surfaces>/spec.md`.
Language of all on-screen copy: French. Content titles are fictional (no real films, no real brands, no real people).

## File
- fileKey `FIGMA-FILE-KEY`, sessionId `9ad07ec6-788e-401a-9788-a71c560892a1` (pass it on every Figma call).
- Load the skills `figma:figma-use` and `figma:figma-generate-design` before the first `use_figma` call; pass
  `skillNames: "figma-use,figma-generate-design"`.
- Work ONLY on the page whose name starts with `Sokoul · Écrans`. Switch to it once per call:
  `const p = figma.root.children.find(p=>p.name.startsWith("Sokoul · Écrans")); await figma.setCurrentPageAsync(p);`
- Stay inside your zone (x range given in your task). Never touch other zones, other pages, components or variables.

## Components (instantiate; never rebuild them)
| Component | Node id | Properties (`setP` keys) | Notes |
|---|---|---|---|
| Barre de navigation | `85:137` | — | 1920 wide; for the current section swap its child instance `Onglet <Section>` to tab variant `Etat=Actif` |
| Onglet (set) | `85:136` | Libellé, Icône | variants `Etat=Repos/Actif/Focus` |
| Barre du bas | `85:187` | — | portrait, 1200 × 128, put at y = 1920 − 128 with `layoutPositioning="ABSOLUTE"` if inside auto-layout |
| Bouton principal (set) | `85:230` | Libellé | `Etat=Repos/Focus` |
| Bouton rond (set) | `85:239` | Icône (icon component id) | `Etat=Repos/Focus` |
| Affiche (set) | `86:128` | Rang, Rang visible | 240 × 360; set the fill of child named `Image` |
| Vignette (set) | `86:142` | Titre, Méta, Progression visible | 448 × 252 image; set fill of child `Image`; resize child `Lu` for progress |
| Ligne de liste (set) | `86:164` | Titre, Valeur, Glyphe visible, Glyphe, Chevron visible | `Etat=Repos/Focus/Désactivé`, 840 × 88 |
| Badge | `86:165` | Libellé | outlined, for 4K/HDR/VF/MULTI and ratings ("IMDb 8,4") |
| Pastille direct | `86:167` | Libellé | the only red in the UI |
| Squelette | `86:170` | — | resize to the content shape for loading states |

Icons (component ids, 24 grid, white; rescale instances with `inst.rescale(size/24)`):
home 71:6 · my-list 71:10 · movies 71:13 · series 71:17 · collections 71:22 · anime 71:26 · tv 71:30 · search 71:34 ·
play 71:37 · pause 71:41 · add 71:45 · check 71:48 · info 71:51 · chevron-right 71:54 · back 71:57 · star 71:60 ·
reminder 71:64 · subtitles 71:67 · audio 71:72 · settings 71:78 · profile 71:81 · live 71:88 · versions 71:93 ·
episodes 71:99 · more 71:102 · record 71:106 · guide 71:109 · skip-back 71:113 · skip-forward 71:117 · fullscreen 71:123 ·
party 71:126 · download 71:131 · sport 71:134 · manga 71:137

Images (imageHash, 1376 × 768 source, use CROP transforms for variety; zoom 0.35–0.9 gives distinct shots):
desert `bd1908ad3db107125a6f07faae290fa0bd1b7c22` (sci-fi film) · neon `592fca7d370540c078e78bf4be1e4f5cdc7626de` (crime series, night city) ·
scooter `dbc5d90b85c17e9e2a0c0b4afb64538e7359cb8f` (sunny comedy) · stade `3d65b15db2359e0272f89fb5f08a1c66f95d752e` (night stadium sport).
You MAY generate at most ONE extra image with `generate_image` (model `gemini-3.1-flash-lite-image`, 2048 × 1152,
"cinematic film still …, no text, no logos") if your surfaces need a different subject; move it into your zone.

## Non-negotiable rules (DESIGN.md)
- Monochrome chrome: black `#000000` page, `#1C1C1E` plates, `#2C2C2E` round buttons, white text, secondary = white 60 %.
  The ONLY colours are the images and the live red `#FF3B30`. No coloured tiles, chips, icons, switches, team colours.
- Type (Inter; sizes on the 1920 frame): hero title 96 Bold −2 % (or logo-style caps with +4 % tracking), page title 64 Bold,
  panel/section title 48 Semi Bold, rail title 36 Semi Bold, row/card title 29–31 Semi Bold, body 29 Regular (line 40),
  secondary 25 Medium white 60 %, badge 20 Bold. Nothing below 20; nothing secondary below 25.
- Margins: landscape 80, portrait 64. One text edge: everything on a page starts at the margin. 8 dp rhythm; 56 above a
  rail title, 20 below. Card gap 32–40. Rails bleed off the right edge.
- Glass (`#1C1C1E` @ 72 % + BACKGROUND_BLUR 60 + 1 px white 12 % stroke) only for overlays: panels, menus, toasts.
- Focus = white `#F5F5F7` fill, ink `#0B0B0C`, lift + shadow (y 18, blur 40, black 50 %). Show exactly one focused element
  per board (it is how the viewer knows where they are).
- No eyebrow/kicker label above a heading. No section numbers. No emoji or text glyphs as icons (use the icon components).
- Raw data never shows (no file names, no provider codes, no "Écartées · 697").

## "Vivant": what every surface must include
1. The main board (landscape 1920 × 1200 and, when your task says so, portrait 1200 × 1920) with real-looking content and
   one focused element.
2. A second board showing the focus moved (e.g. focus in the second rail, hero dimmed to 40 %), or the open panel.
3. A loading board (skeletons in the content's shapes) and an empty/error board with a clear message and a recovery
   button, when the spec has such a state.
4. Motion notes as a small text block under each board (24 Regular, white 60 %): what moves, how long, which curve
   (from DESIGN.md §7).
5. Prototype links between your boards where a tap/OK leads (`node.reactions` with `NAVIGATE`, transition `SMART_ANIMATE`,
   duration 0.3, easing `EASE_OUT`) when the API allows it; skip silently if not.

## Helper library (paste at the top of each script)
```js
const hex=h=>({r:parseInt(h.slice(1,3),16)/255,g:parseInt(h.slice(3,5),16)/255,b:parseInt(h.slice(5,7),16)/255});
const solid=(h,o=1)=>({type:"SOLID",color:hex(h),opacity:o});
const grad=(stops,dir="down")=>({type:"GRADIENT_LINEAR",gradientTransform:dir==="down"?[[0,1,0],[-1,0,1]]:[[1,0,0],[0,1,0]],gradientStops:stops.map(([p,h,a])=>({position:p,color:{...hex(h),a}}))});
for (const s of ["Bold","Semi Bold","Medium","Regular"]) await figma.loadFontAsync({family:"Inter",style:s});
function txt(s,size,style,color="#FFFFFF",o={}){const t=figma.createText();t.fontName={family:"Inter",style};t.characters=s;t.fontSize=size;t.fills=[solid(color,o.op??1)];if(o.ls!==undefined)t.letterSpacing={unit:"PERCENT",value:o.ls};if(o.lh)t.lineHeight={unit:"PIXELS",value:o.lh};if(o.w){t.resize(o.w,t.height);t.textAutoResize="HEIGHT";}if(o.name)t.name=o.name;return t;}
// auto-layout frame, transparent by default (createAutoLayout gives a WHITE fill otherwise)
function al(dir,p={}){const f=figma.createAutoLayout(dir);f.fills=[];Object.assign(f,p);return f;}
const IMG={desert:"bd1908ad3db107125a6f07faae290fa0bd1b7c22",neon:"592fca7d370540c078e78bf4be1e4f5cdc7626de",scooter:"dbc5d90b85c17e9e2a0c0b4afb64538e7359cb8f",stade:"3d65b15db2359e0272f89fb5f08a1c66f95d752e"};
function imgFill(key,w,h,o={}){const R=1376/768,A=w/h;let sx=1,sy=1;if(A<R)sx=A/R;else sy=R/A;const z=o.z||1;sx*=z;sy*=z;const fx=o.fx??0.5,fy=o.fy??0.5;return {type:"IMAGE",scaleMode:"CROP",imageHash:IMG[key],imageTransform:[[sx,0,(1-sx)*fx],[0,sy,(1-sy)*fy]]};}
const node=async id=>await figma.getNodeByIdAsync(id);
function setP(i,map){const pr=i.componentProperties,o={};for(const [k,v] of Object.entries(map)){const key=Object.keys(pr).find(p=>p.split("#")[0]===k);if(key)o[key]=v;}i.setProperties(o);return i;}
async function variant(setId,state){return (await node(setId)).children.find(c=>c.name==="Etat="+state).createInstance();}
async function icon(id,size,op=1){const i=(await node(id)).createInstance();i.rescale(size/24);i.opacity=op;return i;}
function ink(inst,h){for(const n of inst.findAll(x=>x.type==="VECTOR")){if(n.fills.length)n.fills=[solid(h)];if(n.strokes.length)n.strokes=[solid(h)];}}
const SHADOW={type:"DROP_SHADOW",color:{r:0,g:0,b:0,a:0.5},offset:{x:0,y:18},radius:40,spread:0,visible:true,blendMode:"NORMAL"};
function glass(f,r=40){f.fills=[solid("#1C1C1E",0.72)];f.strokes=[solid("#FFFFFF",0.12)];f.strokeWeight=1;f.cornerRadius=r;f.effects=[{type:"BACKGROUND_BLUR",radius:60,visible:true},SHADOW];}
async function navBar(active){const b=(await node("85:137")).createInstance();if(active){const t=b.findOne(n=>n.name==="Onglet "+active);t.swapComponent((await node("85:136")).children.find(c=>c.name==="Etat=Actif"));}return b;}
```

## Gotchas
- `resize()` sets both sizing modes to FIXED: call it before setting `primaryAxisSizingMode="AUTO"` / `layoutSizing*`.
- A frame created with `figma.createAutoLayout` is white unless you clear `fills`.
- Children of an auto-layout frame are positioned by it; use `layoutPositioning="ABSOLUTE"` for overlays.
- Icon strokes do not scale with `resize`: always `rescale`.
- Check every board with one screenshot (`get_screenshot`, maxDimension ≤ 1100) and fix what you see before finishing:
  clipped text, overlaps, white boxes, anything coloured, text under 25 that is secondary.

## Report back
Board ids and names, what states you drew, any rule you could not meet and why. Keep it under 200 words.
