# App Icon and Splash Screen Best Practices
This page outlines guidelines for designing and exporting effective app icons and splash screens.

## Code
- Judge whether the icon reads clearly as a silhouette at small home-screen size.
- Verify the adaptive icon foreground keeps the main graphic inside the safe center circle (66 of 108 dp).
- Decide whether to simplify fine details before shipping.

## Facts
- Android Developers adaptive icons docs checked 2026-12-30 define a 108x108 dp canvas with a 72x72 dp center safe zone (66 dp mask diameter on some launchers).
- Recall from app/README.md dated 2026-12-30 that Sema's bottom-bar pearl uses one color because the colored pearl turns muddy when small.

## Judgment
- Check that launcher PNGs are exported at exact required sizes with no transparency on the background layer.<turn|>
