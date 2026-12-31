# Map of Cudo at 06cbc86

Code made this by using the app and noting which lines run. The numbers are lines. After each touch come the functions that run there and hardly anywhere else, the most telling one first.

Files:
- ArcMenu.kt: app/src/main/java/com/emilioeh/cudo/ui/ArcMenu.kt
- BoardArc.kt: app/src/main/java/com/emilioeh/cudo/ui/BoardArc.kt
- BoardCanvas.kt: app/src/main/java/com/emilioeh/cudo/ui/BoardCanvas.kt
- BoardEditor.kt: app/src/main/java/com/emilioeh/cudo/edit/BoardEditor.kt
- BoardScreen.kt: app/src/main/java/com/emilioeh/cudo/ui/BoardScreen.kt
- BoardStore.kt: app/src/main/java/com/emilioeh/cudo/data/BoardStore.kt
- BoardsScreen.kt: app/src/main/java/com/emilioeh/cudo/ui/BoardsScreen.kt
- Camera.kt: app/src/main/java/com/emilioeh/cudo/model/Camera.kt
- Components.kt: app/src/main/java/com/emilioeh/cudo/ui/Components.kt
- CudoApp.kt: app/src/main/java/com/emilioeh/cudo/ui/CudoApp.kt
- Item.kt: app/src/main/java/com/emilioeh/cudo/model/Item.kt
- ItemDrawing.kt: app/src/main/java/com/emilioeh/cudo/ui/ItemDrawing.kt
- ItemPanel.kt: app/src/main/java/com/emilioeh/cudo/ui/ItemPanel.kt
- LayersPanel.kt: app/src/main/java/com/emilioeh/cudo/ui/LayersPanel.kt
- MiniMap.kt: app/src/main/java/com/emilioeh/cudo/ui/MiniMap.kt
- Photos.kt: app/src/main/java/com/emilioeh/cudo/ui/Photos.kt
- StyleItems.kt: app/src/main/java/com/emilioeh/cudo/ui/StyleItems.kt
- Theme.kt: app/src/main/java/com/emilioeh/cudo/ui/Theme.kt
- ToolIcons.kt: app/src/main/java/com/emilioeh/cudo/ui/ToolIcons.kt

Parts of the screen:
- BoardCanvas, BoardCanvas 39-118: The board: dot paper with its items.
- BoardsScreen, BoardsScreen 73-193
- BackupMenu, BoardsScreen 195-230: The ⋮ menu by the title: back up every board to one file, or bring boards back from one.
- EmptyBoards, BoardsScreen 232-251
- BoardCard, BoardsScreen 253-321
- BoardThumbnail, BoardsScreen 323-337: A small picture of everything on the board, or the board's color sticky when it's empty.
- BoardPreview, BoardsScreen 339-374: The picture for a board with nothing on it yet: dot paper and a sticky note in the board's
- ArcMenu, ArcMenu 108-244: A quarter-circle menu in a bottom corner, made for the thumb.
- Hub, ArcMenu 246-306: The corner button: opens the menu, or folds it away.
- BoardScreen, BoardScreen 163-810
- EditOverlay, BoardScreen 812-854: The text box shown over a sticky or text item while you type in it.
- TypingRoom, BoardScreen 856-868: Tells the editor how much of the board the top bar, the keyboard and the Done button cover
- DoneTyping, BoardScreen 875-895: A Done button just above the keyboard while typing.
- TopNotes, BoardScreen 911-928: Short notes at the top of the board: photos being added, or how cropping works.
- PlaceHint, BoardScreen 956-985
- TopPill, BoardScreen 991-1057: Back, the board's name on the open screen, then undo and redo, in one small bar at the top
- EdgeHandle, BoardScreen 1059-1078: A thin tab on the left edge that opens the frames and layers list.
- ExportRunner, BoardScreen 1130-1190: Exports what the menu asked for, then saves it to the phone or shares it.
- ExportDialog, BoardScreen 1239-1305: Asks which format to export in, then saves to the phone or shares.
- CudoApp, CudoApp 161-207
- MiniMap, MiniMap 36-138: A small map of the whole board with a box for what's on screen.
- CudoTheme, Theme 145-154
- Chrome, Components 32-48: A floating white card over the board, for the top bar, the tool bar and the zoom buttons.

On the board: f1 is a frame, b1 is a box, b2 is a box, s1 is a sticky, t1 is a text, p1 is a photo. b1 and b2 are a group.

What each touch does and runs:
- unfold: it shows "Back to boards", "Board menu", "Undo" disabled, "Redo" disabled, "Frames and layers" and 4 more
  runs: BoardsScreen.BoardsScreen 84-90,93,96-132,135-164; BoardsScreen.BoardCard 263-301,318-321; BoardScreen.BoardScreen 184-186,204-205,212,232; Photos.load 92-105,111,115-120,125-127
- tap (target="Board menu"): it shows "Sample Board", "Rename", "Export", "Move menu to the other side", "Duplicate board" and 1 more
  runs: BoardScreen.TopPill 1016-1024,1029-1038; ToolIcons.Flip 459; ToolIcons.Pencil 467; ArcMenu.Hub 286-289
- tap (target="Frames and layers"): it shows "Close frames and layers", "Frames and layers", "Frames (1)" selected, "Layers (6)", "Frame 1" and 1 more
  runs: LayersPanel.LayersPanel 74-90,97-109,113-133; BoardScreen.BoardScreen 424-427,563-574,669-685,735; LayersPanel.layerName 41-42,47-50; LayersPanel.layerIcon 55,64,67
- tap (target="Open menu"): it shows "Move mode, tap for select", "Sticky notes", "Add items", "Close menu"
  runs: BoardScreen.BoardScreen 510,513-514,517-518,521; BoardArc.arcItems 84-91; ToolIcons.Move 327; ToolIcons.Sticky 48
- tap (target="Zoom 100%, tap for 100%"): nothing that can be seen
  runs: Camera.withZoom 59; Camera.clampZoom 67; ArcMenu.Hub 286-289; Camera.Camera 11-12
- tap (target="Fit board"): it shows "115%" "Zoom 115%, tap for 100%"
  runs: BoardEditor.fitBoard 1636-1637,1641-1643; Camera.fitting 52-55; Camera.withZoom 59; Camera.clampZoom 67
- tap (target="f1"): it shows "Style, arrange and align", "Select more", "Duplicate", "Export", "Lock" and 2 more
  runs: BoardCanvas.Start 37; Item.contains 286-292; ItemDrawing.drawSelection 539-547; Item.titleWidth 328
- tap (target="f1") > drag (target="f1", from="bottom right", dx=40, dy=0): saved size of f1: it gets wider (240 -> 280)
  runs: Item.resizeCorner 486-493,498,503-510; BoardEditor.handleAt 560-564,570-576; ItemDrawing.drawSelection 539-547; Item.squareSnap 767-768
- tap (target="f1") > drag (target="f1", from="bottom right", dx=-30, dy=0): saved size of f1: it gets narrower (240 -> 210)
  runs: Item.resizeCorner 486-493,498,503-510; BoardEditor.handleAt 560-564,570-576; ItemDrawing.drawSelection 539-547; Item.squareSnap 767-768
- tap (target="f1") > drag (target="f1", from="bottom right", dx=40, dy=40): saved size of f1: it gets wider (240 -> 280) and taller (150 -> 190), same proportions
  runs: Item.resizeCorner 486-493,498,503-510; BoardEditor.handleAt 560-564,570-576; ItemDrawing.drawSelection 539-547; Item.squareSnap 767-768
- tap (target="f1") > drag (target="f1", dx=30, dy=30): saved place of f1: moved by 30 across, 30 down
  runs: BoardEditor.frameContents 425-431; BoardEditor.carriedBy 436-441; Item.covers 336-339; Item.contains 286-292
- double_tap (target="f1"): it shows "Style, arrange and align", "Select more", "Duplicate", "Export", "Lock" and 2 more
  runs: Item.contains 286-292; ItemDrawing.drawSelection 539-547; Item.titleWidth 328; BoardEditor.tap 582-583,588-589,594-595,606-609
- long_press (target="f1"): it shows "Style, arrange and align", "Select more", "Duplicate", "Export", "Lock" and 2 more
  runs: Item.contains 286-292; BoardEditor.longPress 624-629; BoardCanvas.waitForAllUp 170-174; BoardCanvas.BoardCanvas 72,77-78
- tap (target="b1"): it draws a box around b1 and b2 together; it shows "Style, arrange and align", "Select more", "Duplicate", "Export", "Lock" and 2 more (the same with 1 more)
  runs: ItemDrawing.drawGroupBox 560-568,571-576; BoardEditor.tap 582-583,588-589,594-595,606-609; BoardEditor.groupHandles 538-546; ArcMenu.ArcMenu 154-171
- tap (target="b1") > drag (target="b1", from="bottom right", dx=40, dy=0): saved place of b1: moved by 40 across; saved place of b2: moved by 40 across
  runs: BoardEditor.dragTo 723-730; BoardEditor.handleAt 551-555; ItemDrawing.drawGroupBox 560-568,571-576; BoardEditor.startMove 694-697,711
- tap (target="b1") > drag (target="b1", from="bottom right", dx=-30, dy=0): saved place of b1: moved by -30 across; saved place of b2: moved by -30 across
  runs: BoardEditor.dragTo 723-730; BoardEditor.handleAt 551-555; ItemDrawing.drawGroupBox 560-568,571-576; BoardEditor.startMove 694-697,711
- tap (target="b1") > drag (target="b1", from="bottom right", dx=40, dy=40): saved place of b1: moved by 40 across, 40 down; saved place of b2: moved by 40 across, 40 down (the same with 2 more)
  runs: BoardEditor.dragTo 723-730; BoardEditor.handleAt 551-555; ItemDrawing.drawGroupBox 560-568,571-576; BoardEditor.startMove 694-697,711
- double_tap (target="b1"): it draws a box around b1 and b2 together; it shows "Style, arrange and align", "Select more", "Duplicate", "Export", "Lock" and 2 more (the same with 1 more)
  runs: ItemDrawing.drawGroupBox 560-568,571-576; BoardEditor.tap 582-583,588-589,594-595,606-609; BoardEditor.groupHandles 538-546; ArcMenu.ArcMenu 154-171
- long_press (target="b1"): it draws a box around b1 and b2 together; it shows "Style, arrange and align", "Select more", "Duplicate", "Export", "Lock" and 2 more (the same with 1 more)
  runs: BoardEditor.longPress 624-629; BoardCanvas.waitForAllUp 170-174; BoardCanvas.BoardCanvas 72,77-78; ItemDrawing.drawGroupBox 560-568,571-576
- tap (target="b2") > drag (target="b2", from="bottom right", dx=40, dy=0): saved size of b1: it gets wider (90 -> 107) and taller (70 -> 83), same proportions; saved size of b2: it gets wider (90 -> 107) and taller (70 -> 83), same proportions; the letters of b1 get bigger (
  runs: BoardEditor.dragTo 716-717,732-733,739,743-754; Item.scaledFrom 517-525; BoardEditor.handleAt 551-558; BoardEditor.dragPoint 666-670
- tap (target="b2") > drag (target="b2", from="bottom right", dx=-30, dy=0): nothing that can be seen
  runs: BoardEditor.dragTo 716-717,732-733,739,743-754; Item.scaledFrom 517-525; BoardEditor.handleAt 551-558; BoardEditor.dragPoint 666-670
- tap (target="b2") > drag (target="b2", from="bottom right", dx=40, dy=40): saved size of b1: it gets wider (90 -> 141) and taller (70 -> 110), same proportions; saved size of b2: it gets wider (90 -> 141) and taller (70 -> 110), same proportions; the letters of b1 get bigger
  runs: BoardEditor.dragTo 716-717,732-733,739,743-754; Item.scaledFrom 517-525; BoardEditor.handleAt 551-558; BoardEditor.dragPoint 666-670
- tap (target="s1"): it draws a box around s1; it shows "Style, arrange and align", "Select more", "Duplicate", "Export", "Lock" and 2 more (the same with 1 more)
  runs: BoardEditor.tap 582-583,588-589,594-595,606-609; ArcMenu.ArcMenu 154-171; BoardEditor.frameCornerAt 446-452; ArcMenu.Hub 274-275,295-302
- tap (target="s1") > drag (target="s1", from="bottom right", dx=40, dy=0): saved size of s1: it gets wider (120 -> 160)
  runs: Item.resizeCorner 486-493,498,503-510; ItemDrawing.stickyFont 149-155,158-159; BoardEditor.handleAt 560-564,570-576; Item.squareSnap 767-768
- tap (target="s1") > drag (target="s1", from="bottom right", dx=-30, dy=0): saved size of s1: it gets narrower (120 -> 90)
  runs: Item.resizeCorner 486-493,498,503-510; ItemDrawing.stickyFont 149-155,158-159; BoardEditor.handleAt 560-564,570-576; Item.squareSnap 767-768
- tap (target="s1") > drag (target="s1", from="bottom right", dx=40, dy=40): saved size of s1: it gets wider (120 -> 160) and taller (100 -> 140), same proportions
  runs: Item.resizeCorner 486-493,498,503-510; ItemDrawing.stickyFont 149-155,158-159; BoardEditor.handleAt 560-564,570-576; Item.squareSnap 767-768
- tap (target="s1") > drag (target="s1", dx=30, dy=30): saved place of s1: moved by 30 across, 30 down (the same with 1 more)
  runs: BoardEditor.tinyGrab 527-532; BoardEditor.dragTo 723-730; BoardEditor.startMove 694-697,711; BoardEditor.wantsLoupe 680-684
- double_tap (target="s1"): it draws a box around s1; it shows holds "Sample note", "Done"
  runs: BoardScreen.DoneTyping 877-883,886-894; BoardEditor.startEditing 1049-1061; Components.Chrome 34-47; BoardScreen.EditOverlay 814-841,845-853
- long_press (target="s1"): it draws a box around s1; it shows "Style, arrange and align", "Select more", "Duplicate", "Export", "Lock" and 2 more (the same with 1 more)
  runs: BoardEditor.longPress 624-629; BoardCanvas.waitForAllUp 170-174; BoardCanvas.BoardCanvas 72,77-78; ArcMenu.ArcMenu 154-171
- tap (target="t1") > drag (target="t1", from="bottom right", dx=40, dy=0): saved size of t1: it gets wider (150 -> 190) and less tall (36 -> 25) (the same with 1 more)
  runs: Item.resizeCorner 486-493,496-497,508-510; BoardEditor.fitText 1028-1033; BoardEditor.handleAt 560-564,570-576; BoardEditor.dragTo 716-717,732-737
- tap (target="t1") > drag (target="t1", from="bottom right", dx=-30, dy=0): saved size of t1: it gets narrower (150 -> 120) and taller (36 -> 53)
  runs: Item.resizeCorner 486-493,496-497,508-510; BoardEditor.fitText 1028-1033; BoardEditor.handleAt 560-564,570-576; BoardEditor.dragTo 716-717,732-737
- double_tap (target="t1"): it shows holds "Hello Cudo board", "Done"
  runs: BoardScreen.DoneTyping 877-883,886-894; BoardEditor.startEditing 1049-1061; Components.Chrome 34-47; BoardScreen.EditOverlay 814-841,845-853
- tap (target="p1"): it shows "Style, arrange and align", "Select more", "Duplicate", "Export", "Lock" and 2 more
  runs: BoardScreen.BoardScreen 424-427,542-549; BoardScreen.keepClear 1225-1231; BoardEditor.tap 582-583,588-589,594-595,606-609; ArcMenu.ArcMenu 154-171
- tap (target="p1") > drag (target="p1", from="bottom right", dx=40, dy=0): saved size of p1: it gets wider (90 -> 130) and taller (60 -> 87), same proportions (the same with 1 more)
  runs: Item.resizeCorner 486-493,498-502,508-510; BoardEditor.handleAt 560-564,570-576; BoardEditor.dragTo 716-717,732-737; BoardEditor.sizeLabel 673-674
- tap (target="p1") > drag (target="p1", from="bottom right", dx=-30, dy=0): nothing that can be seen
  runs: Item.resizeCorner 486-493,498-502,508-510; BoardEditor.handleAt 560-564,570-576; BoardEditor.dragTo 716-717,732-737; BoardEditor.sizeLabel 673-674
- tap (target="p1") > drag (target="p1", dx=30, dy=30): saved place of p1: moved by 30 across, 30 down
  runs: BoardEditor.tinyGrab 527-532; BoardEditor.dragPoint 666-670; BoardEditor.dragTo 716-717,723-730; BoardEditor.startMove 694-697,711
- double_tap (target="p1"): it shows "Style, arrange and align", "Select more", "Duplicate", "Export", "Lock" and 2 more
  runs: BoardScreen.BoardScreen 424-427,542-549; BoardScreen.keepClear 1225-1231; BoardEditor.tap 582-583,588-589,594-595,606-609; ArcMenu.ArcMenu 154-171
- long_press (target="p1"): it shows "Style, arrange and align", "Select more", "Duplicate", "Export", "Lock" and 2 more
  runs: BoardScreen.BoardScreen 424-427,542-549; BoardEditor.longPress 624-629; BoardScreen.keepClear 1225-1231; BoardCanvas.waitForAllUp 170-174
- tap (target="f1") > tap (target="Style, arrange and align"): it shows "Style" selected, "Arrange", "Align", "Style", "Frame" and 14 more
  runs: ItemPanel.ItemPanel 95-104,130-190; BoardScreen.BoardScreen 424-427,554-555,563-585,588-589; ItemPanel.styleSections 277-280,290-300,343-346,349-353; StyleItems.colorItems 39,45-58
- tap (target="f1") > tap (target="Style, arrange and align") > tap (target="p1"): it draws a box around p1; it shows "Photo", "Crop photo", "Remove background", "Border", "/" "No color" selected and 5 more
  runs: ItemPanel.styleSections 277-280,290-300,330-340,375; ItemPanel.ItemPanel 95-104,130-150,154-190; ItemPanel.PanelCell 197-249,252-253; BoardScreen.BoardScreen 541,554-555,717-723,728-733
- tap (target="f1") > tap (target="Select more"): it shows "Tap items to add or remove them", "Select more" selected
  runs: BoardScreen.TopNotes 913-917,920-927; BoardArc.itemActions 181-182; ArcMenu.ArcMenu 175-187,202-205; Components.Chrome 34-47
- tap (target="f1") > tap (target="Select more") > tap (target="p1"): only the drawing changes
  runs: BoardEditor.tap 582-583,588-589,594-595,606-612; BoardScreen.keepClear 1225-1232; BoardEditor.togglePicked 315-317; ArcMenu.ArcMenu 202-205
- tap (target="f1") > tap (target="Duplicate"): it draws a box around da9b3f; saved items[da9b3f] is new: kind="Frame", title="Frame 1", x=24, y=-146, w=240, h=150, fontSize=24
  runs: BoardEditor.duplicate 1484-1515,1518-1521; BoardEditor.frameContents 425-431; ArcMenu.ArcMenu 175-187; BoardEditor.carriedBy 436-441
- tap (target="f1") > tap (target="Duplicate") > tap (target="p1"): only the drawing changes
  runs: BoardScreen.BoardScreen 424-427,542-549; BoardScreen.keepClear 1225-1231; BoardEditor.tap 582-583,588-589,594-595,606-609; BoardStore.updateCamera 110-112
- tap (target="f1") > tap (target="Lock"): saved items[f1].locked: false -> true; it shows "Unlock" selected, "Delete" disabled
  runs: BoardEditor.toggleLock 1429-1434; ItemDrawing.drawSelection 518-523; ArcMenu.ArcMenu 175-187,202-205; BoardArc.itemActions 186
- tap (target="f1") > tap (target="Lock") > tap (target="p1"): it shows "Lock", "Delete"
  runs: BoardScreen.BoardScreen 424-427,542-549; BoardScreen.keepClear 1225-1231; BoardEditor.tap 582-583,588-589,594-595,606-609; BoardStore.updateCamera 110-112
- tap (target="f1") > tap (target="Close menu"): it shows "Open menu"
  runs: BoardScreen.BoardScreen 510-511,521,541; BoardArc.back 48-50; BoardArc.close 43-44; ItemDrawing.drawSelection 539-547
- tap (target="f1") > tap (target="Close menu") > tap (target="p1"): it shows "Select more", "Duplicate", "Export", "Lock", "Close menu" and 1 more
  runs: BoardScreen.BoardScreen 424-427,542-549; BoardScreen.keepClear 1225-1231; BoardEditor.tap 582-583,588-589,594-595,606-609; ArcMenu.ArcMenu 154-171
- double_tap (target="s1") > type (target="Sample note", text=""): saved items[s1].text: "Sample note" -> ""; it shows holds ""
  runs: BoardScreen.EditOverlay 814-853; BoardEditor.keepTypingInView 257-280; BoardEditor.setText 1064-1067; ItemDrawing.stickyFont 149-155,158-159
- double_tap (target="s1") > type (target="Sample note", text="") > tap (target="p1"): it shows "Frames and layers", "Mini map. Tap to move the view there", "Open menu", "100%" "Zoom 100%, tap for 100%", "Fit board" (the same with 2 more)
  runs: ArcMenu.Hub 251-257,274-275,286-289,295-302; BoardEditor.finishEditing 1070-1078; BoardEditor.restoreViewAfterTyping 288-293; BoardEditor.tap 582-586
- double_tap (target="s1") > type (target="Sample note", text="Quite another name"): saved items[s1].text: "Sample note" -> "Quite another name"; it shows holds "Quite another name"
  runs: BoardScreen.EditOverlay 814-853; BoardEditor.keepTypingInView 257-280; BoardEditor.setText 1064-1067; ItemDrawing.stickyFont 149-155,158-159
- double_tap (target="t1") > type (target="Hello Cudo board", text=""): saved size of t1: it gets less tall (36 -> 25); saved items[t1].text: "Hello Cudo board" -> ""; it shows holds ""
  runs: BoardScreen.EditOverlay 814-853; BoardEditor.keepTypingInView 257-280; BoardEditor.setText 1064-1067; BoardEditor.fitText 1028-1033
- double_tap (target="t1") > type (target="Hello Cudo board", text="") > tap (target="p1"): saved items[t1] is gone; it shows "Frames and layers", "Mini map. Tap to move the view there", "Open menu", "100%" "Zoom 100%, tap for 100%", "Fit board"
  runs: ArcMenu.Hub 251-257,274-275,286-289,295-302; BoardEditor.finishEditing 1070-1078; BoardEditor.restoreViewAfterTyping 288-293; BoardEditor.tap 582-586
- double_tap (target="t1") > type (target="Hello Cudo board", text="Quite another name"): saved size of t1: it gets taller (36 -> 53); saved items[t1].text: "Hello Cudo board" -> "Quite another name"; it shows holds "Quite another name"
  runs: BoardScreen.EditOverlay 814-853; BoardEditor.keepTypingInView 257-280; BoardEditor.setText 1064-1067; BoardEditor.fitText 1028-1033
