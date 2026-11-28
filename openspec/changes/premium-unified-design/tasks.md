## 1. Authority
- [x] 1.1 DESIGN.md (world, grid, tokens, type, icons, components, motion)
- [x] 1.2 OpenSpec change premium-unified-design with one capability per surface

## 2. Figma system
- [x] 2.1 Variables "Sokoul" set to DESIGN.md values (monochrome)
- [x] 2.2 Components rebuilt: Onglet, Barre de navigation, Barre du bas, Bouton principal, Bouton rond, Affiche, Vignette, Ligne de liste, Panneau, Badge, Pastille direct, Squelette
- [x] 2.3 Motion board updated (D8)

## 3. Figma screens (landscape 1920×1200 and portrait 1200×1920, each with focus, loading and empty/error states)
- [x] 3.1 Home
- [x] 3.2 Title page
- [x] 3.3 Player (controls, audio/subtitle panel, sources panel, buffering)
- [x] 3.4 Live TV guide and sport
- [x] 3.5 Search
- [x] 3.6 Settings (index and a page)
- [x] 3.7 Profile choice
- [ ] 3.8 Prototype links Home → Title → Player → panel, with Smart Animate (partial: Home rail → focus board, Title episodes → page bottom, Player versions ↔ buffering, Search no-result → results, Settings portrait index → Lecture)

## 4. Code (follows owner approval of section 3)
- [ ] 4.1 Theme.kt tokens and type scale
- [ ] 4.2 ScaledRoot by short side; bottom bar on tablet portrait (bottom bar part: Superseded 2026-11-25: the bottom bar was removed on purpose; all navigation is in the top menu behind the avatar/icon on every form factor.)
- [ ] 4.3 Components in ui/*
- [ ] 4.4 Screens, one PR per surface, verified on the Galaxy Tab S7 FE and Google TV
