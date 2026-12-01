# NOOP design prototypes

The interactive HTML screens in this folder are visual and flow prototypes for the Android redesign. They use fictitious health readings and do not read or write device data.

## Visual foundation

`whoop-inspired.css` is the shared token and component foundation. It is inlined into each screen so prototypes stay standalone and work in the preview renderer. After editing the shared foundation, run:

```powershell
.\docs\design\prototypes\sync-visual-foundation.ps1
```

The target is grounded in the WHOOP screenshots supplied in `docs/reference/whoop-screenshots/`: graphite backgrounds, charcoal surfaces without decorative blue borders, strong score rings, stable semantic colors, large numbers, and readable time-based charts. NOOP keeps its own name, routes, terms, calculations, and data sources.

The durable direction lives in the root [DESIGN.md](../../../DESIGN.md). The Android screen plan and code mapping live in [ANDROID_REDESIGN_BOARD.md](../ANDROID_REDESIGN_BOARD.md).
The release gate and live delivery checklist live in [ANDROID_RELEASE_TODO.md](../ANDROID_RELEASE_TODO.md).

## Current scope

- `home/` and `sleep/` show the priority morning and night-review journeys.
- The shared visual foundation is also applied to the other standalone screens.
- Each screen has its own README with route mapping and unimplemented behaviors.
- Prototype controls marked as simulation never imply that a real strap, alarm, or database operation occurred.

These prototypes are not the shipped Android UI. Compose implementation and device screenshots are separate work and remain part of the redesign.
