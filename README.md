# Allpick AR 3D Ruler (`org.allpick.arruler`)

High-accuracy Android AR 3D Tape Measure & 2D/3D Room Floor Plan app built with **Google ARCore 1.57.0** (Raw Depth API + Confidence Map) and pure OpenGL ES 2.0.

## Key Features
- **Hybrid High-Accuracy Engine**:
  - ARCore `Plane` hit-testing + `RAW_DEPTH_ONLY` 3x3 median depth unprojection + confidence map (`HIGH` / `MEDIUM` / `LOW` live traffic-light HUD)
  - 7-frame rolling median point stabilizer to eliminate hand-jitter
  - Unified floor-plane projection + optional **90° orthogonal wall snap** + magnetic loop closure
  - **Reference Scale Calibration** (Credit Card `8.56 cm`, A4 `29.7 cm`, `1 m`, or custom)
- **3 Measurement Modes**:
  1. **Straight Tape**: Point-to-point 3D distance with live floating readout
  2. **Polygon & Area**: Multi-segment perimeter & auto area (`m²`, Korean `평`, `ft²`, Japanese `畳`)
  3. **3D Room Floorplan**: Floor corners + ceiling height → interactive **2D Dimensioned Blueprint** & **3D Rotatable Isometric Room Preview** + offline **PNG & A4 PDF export**
- **Instant 4-Language Live UI Switching**:
  - `한국어 (KO)` · `English (EN)` · `中文 (简体)` · `日本語 (JA)` via AndroidX `AppCompatDelegate.setApplicationLocales`

## Note on Accuracy
AR measurements depend on lighting, surface texture, and camera sensors (~1–3% typical variance, improvable with reference calibration) and are not a substitute for certified construction measurement tools.
