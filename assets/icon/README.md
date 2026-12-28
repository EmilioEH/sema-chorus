# Sema Chorus icon
**Chosen: the bigger size.** Emilio picked it on Dec 27, 2026, 10:25 AM.

- `android/res/`: the pieces for the app (adaptive icon, one-color themed version, notification icon `ic_stat_sema`). `android-bigger/res/` holds the same pictures (only file metadata differs).
- `sema-icon-master.svg`: master with grain. `sema-icon-clean-shapes.svg`: same, no grain. `sema-icon-one-color.svg`: themed version.
- `sema-icon-home-screen.png`: mockup of the chosen size.
- `regular/`: the size not chosen, kept as a spare. `sema-icon-preview.png` and `sema-icon-size-options.png` are from before the pick.

The bigger symbol reaches 37.8dp from the center, past Android's 33dp safe area, so launchers with round icons clip the two dots. It fits Samsung's shape. Not yet seen on a real phone.
Colors: background #1D221C, ochre #E9A131, brick #E05432, sage #6B9074, lilac #A593BF, dots #FDECDA.
Scripts are in `source/`; export.py takes OUT and SC (1.1454545 = bigger, 1 = regular).
