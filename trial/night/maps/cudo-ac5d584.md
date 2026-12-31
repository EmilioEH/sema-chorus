# Map of Cudo at ac5d584

Code made this by using the app and noting which lines run. The numbers are lines. After each touch come the functions that run there and hardly anywhere else, the most telling one first.

Files:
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
- StyleControls.kt: app/src/main/java/com/emilioeh/cudo/ui/StyleControls.kt
- Theme.kt: app/src/main/java/com/emilioeh/cudo/ui/Theme.kt
- ToolIcons.kt: app/src/main/java/com/emilioeh/cudo/ui/ToolIcons.kt

Parts of the screen:
- BoardCanvas, BoardCanvas 39-144: The board: dot paper with its items.
- BoardsScreen, BoardsScreen 68-152
- EmptyBoards, BoardsScreen 154-173
- BoardCard, BoardsScreen 175-243
- BoardThumbnail, BoardsScreen 245-259: A small picture of everything on the board, or the board's color sticky when it's empty.
- BoardPreview, BoardsScreen 261-296: The picture for a board with nothing on it yet: dot paper and a sticky note in the board's
- BoardScreen, BoardScreen 159-511
- EditOverlay, BoardScreen 513-555: The text box shown over a sticky or text item while you type in it.
- TypingRoom, BoardScreen 557-569: Tells the editor how much of the board the top bar, the keyboard and the Done button cover
- DoneTyping, BoardScreen 576-596: A Done button just above the keyboard while typing.
- TopNotes, BoardScreen 612-629: Short notes at the top of the board: photos being added, or how cropping works.
- PlaceHint, BoardScreen 657-681
- TopBar, BoardScreen 683-749
- ToolBar, BoardScreen 751-784
- PointerButton, BoardScreen 786-812: The pointer: shows Move or Select, whichever is in use, and opens a menu to switch.
- LineToolButton, BoardScreen 814-837: The arrow tool: shows Arrow or Line, whichever it makes, and opens a menu to pick.
- FrameToolButton, BoardScreen 839-855: The frame tool: opens a menu of screen sizes.
- ShapeToolButton, BoardScreen 871-888: The shape tool: shows the shape it draws and opens a menu to pick another.
- MoreToolButton, BoardScreen 890-904: More tools: stitching screenshots, and collages.
- PointerRow, BoardScreen 975-995
- ToolButton, BoardScreen 997-1000
- LabeledButton, BoardScreen 1002-1040: An icon with its name written under it, so every button says what it does.
- SidePanel, BoardScreen 1275-1385
- PanelLabel, BoardScreen 1399-1407
- ExportDialog, BoardScreen 1409-1521: Export the board or a frame as a picture or PDF, then save it to the phone or share it.
- CudoApp, CudoApp 116-153
- CudoTheme, Theme 145-154
- Chrome, Components 32-48: A floating white card over the board, for the top bar, the tool bar and the zoom buttons.

On the board: f1 is a frame, b1 is a box, b2 is a box, s1 is a sticky, t1 is a text, p1 is a photo.

What each touch does and runs:
- unfold: it shows "Sample Board", "100%" "Zoom 100 percent", "Back to boards", "Undo" disabled, "Redo" disabled and 19 more
  runs: BoardScreen.SidePanel 1282-1292,1295-1346,1349,1355; BoardScreen.BoardScreen 178-180,199,203,257-258; BoardsScreen.BoardsScreen 79-116,119-142,151-152; BoardScreen.TopBar 689-710,717,724-725,728-740
- tap (target="Sample Board"): it shows "Rename board", "Name" holds "Sample Board", "Cancel", "Save"
  runs: BoardScreen.BoardScreen 448-454,502-505; Components.RenameDialog 55-83; BoardStore.cleanName 204
- tap (target="Zoom 100 percent"): nothing that can be seen
  runs: BoardScreen.TopBar 741-742; Camera.withZoom 59; Camera.clampZoom 67; Camera.Camera 11-12
- tap (target="Move. Tap to switch"): it shows "Move One finger moves the board" "In use" selected, "Select One finger draws a box to pick items"
  runs: BoardScreen.PointerButton 791-802,808-812; BoardScreen.PointerRow 976-995; ToolIcons.Select 36
- tap (target="Frame. Tap to pick a screen size"): it shows "Fold cover screen 412.0 by 960.0", "Fold inner screen 750.0 by 832.0", "Android phone 412.0 by 915.0", "iPhone 393.0 by 852.0", "Tablet 800.0 by 1280.0" and 1 more
  runs: BoardScreen.FrameToolButton 841-847,853-855; Item.Device 61; BoardScreen.PointerRow 976-987,990-995
- tap (target="Sticky note"): saved items[47cef5] is new: kind="Sticky", w=180, h=180, fontSize=24; it shows holds "", "Done"
  runs: BoardEditor.newItem 677-679; Item.defaultFor 626-627,633; BoardEditor.place 744-746,749,754-760; BoardScreen.BoardScreen 331-333,342-344,352,448
- tap (target="Text"): saved items[83afc5] is new: kind="Text", y=2, w=240, h=28, fontSize=24; it shows holds "", "Done"
  runs: BoardEditor.newItem 677-678,684; Item.defaultFor 626,629,633; BoardEditor.place 744-746,749,754-760; BoardScreen.BoardScreen 331-333,342-344,352,448
- tap (target="Box. Tap to pick a shape"): it shows "Box Round its corners in Style", "Circle Round, or an oval if you stretch it", "Diamond A decision in a flow chart", "Triangle Point it any way by turning it"
  runs: BoardScreen.ShapeToolButton 873-880,886-888; BoardScreen.shapeNote 864-869; BoardScreen.shapeIcon 857-862; BoardScreen.PointerRow 976-987,990-995
- tap (target="Arrow. Tap to pick arrow or line"): it shows "Arrow Points from one item to another", "Line A plain line, no arrowhead"
  runs: BoardScreen.LineToolButton 816-827,833-837; ToolIcons.Line 313; BoardScreen.PointerRow 976-987,990-995
- tap (target="Photo"): nothing that can be seen
  runs: BoardScreen.BoardScreen 331-336,339,352; BoardEditor.finishEditing 818
- tap (target="More tools"): it shows "Stitch screenshots Join them into one picture", "Collage Comes in the next test build" disabled
  runs: BoardScreen.MoreToolButton 892-897,901-904; BoardScreen.MenuRow 1198-1210; ToolIcons.Stitch 136; ToolIcons.Collage 175
- tap (target="f1"): it shows "Red", "Black", "Yellow", "Blue", "Purple" and 10 more
  runs: StyleControls.Rainbow 67-69; StyleControls.HueStops 72; BoardCanvas.Start 37; Item.contains 265-266,270-280,289-290
- tap (target="f1") > drag (target="f1", from="bottom right", dx=40, dy=0): saved size of f1: it gets wider (240 -> 280)
  runs: Item.resizeCorner 472-480,485,491-493; BoardEditor.handleAt 403-407,412-416; BoardEditor.dragTo 526-529,539-541,603; BoardCanvas.BoardCanvas 67,81-84,89-97
- tap (target="f1") > drag (target="f1", from="bottom right", dx=-30, dy=0): saved size of f1: it gets narrower (240 -> 210)
  runs: Item.resizeCorner 472-480,485,491-493; BoardEditor.handleAt 403-407,412-416; BoardEditor.dragTo 526-529,539-541,603; BoardCanvas.BoardCanvas 67,81-84,89-97
- tap (target="f1") > drag (target="f1", from="bottom right", dx=40, dy=40): saved size of f1: it gets wider (240 -> 280) and taller (150 -> 190), same proportions (the same with 2 more)
  runs: Item.resizeCorner 472-480,485,491-493; BoardEditor.handleAt 403-407,412-416; BoardEditor.dragTo 526-529,539-541,603; BoardCanvas.BoardCanvas 67,81-84,89-97
- tap (target="f1") > drag (target="f1", dx=30, dy=30): saved place of f1: moved by 30 across, 30 down
  runs: BoardEditor.frameContents 330-336; BoardEditor.carriedBy 341-346; Item.covers 322-325; Item.contains 265-266,270-280,289-290
- double_tap (target="f1"): it shows "Red", "Black", "Yellow", "Blue", "Purple" and 10 more
  runs: Item.contains 265-266,270-280,289-290; BoardScreen.MoreColorsQuick 1247-1264,1268-1272; Item.titleWidth 314; StyleControls.ColorDot 82-107,111-113
- long_press (target="f1"): it shows "Red", "Black", "Yellow", "Blue", "Purple" and 10 more
  runs: Item.contains 265-266,270-280,289-290; BoardEditor.longPress 462-467; BoardCanvas.waitForAllUp 146-150; BoardCanvas.BoardCanvas 67,71,76-77
- tap (target="b1"): it draws a box around b1; it shows "Red", "Black", "Yellow", "Blue" selected, "Purple" and 10 more
  runs: BoardScreen.MoreColorsQuick 1247-1264,1268-1272; StyleControls.ColorDot 82-107,111-113; BoardEditor.tap 422-423,428-429,434-435,446-449; BoardScreen.ShapeButton 908-912,920-921
- tap (target="b1") > drag (target="b1", from="bottom right", dx=40, dy=0): saved size of b1: it gets wider (90 -> 130) (the same with 1 more)
  runs: Item.resizeCorner 472-480,485,491-493; BoardEditor.handleAt 403-407,412-416; BoardScreen.ShapeButton 908-912,920-921; BoardEditor.dragTo 526-529,539-541,603
- tap (target="b1") > drag (target="b1", from="bottom right", dx=-30, dy=0): saved size of b1: it gets narrower (90 -> 60) (the same with 1 more)
  runs: Item.resizeCorner 472-480,485,491-493; BoardEditor.handleAt 403-407,412-416; BoardScreen.ShapeButton 908-912,920-921; BoardEditor.dragTo 526-529,539-541,603
- tap (target="b1") > drag (target="b1", from="bottom right", dx=40, dy=40): saved size of b1: it gets wider (90 -> 130) and taller (70 -> 110) (the same with 1 more)
  runs: Item.resizeCorner 472-480,485,491-493; BoardEditor.handleAt 403-407,412-416; BoardScreen.ShapeButton 908-912,920-921; BoardEditor.dragTo 526-529,539-541,603
- tap (target="b1") > drag (target="b1", dx=30, dy=30): saved place of b1: moved by 30 across, 30 down (the same with 4 more)
  runs: BoardEditor.dragTo 526-537,603; BoardEditor.dragStart 470-475,483,490-492,495; BoardEditor.startMove 505-508,522; BoardEditor.carriedBy 341-343,346
- double_tap (target="b1"): it draws a box around b1; it shows "Red", "Black", "Yellow", "Blue" selected, "Purple" and 10 more
  runs: BoardScreen.MoreColorsQuick 1247-1264,1268-1272; StyleControls.ColorDot 82-107,111-113; BoardEditor.tap 422-423,428-429,434-435,446-449; BoardScreen.ShapeButton 908-912,920-921
- long_press (target="b1"): it draws a box around b1; it shows "Red", "Black", "Yellow", "Blue" selected, "Purple" and 10 more
  runs: BoardEditor.longPress 462-467; BoardCanvas.waitForAllUp 146-150; BoardCanvas.BoardCanvas 67,71,76-77; BoardScreen.MoreColorsQuick 1247-1264,1268-1272
- tap (target="b2"): it draws a box around b2; it shows "Red", "Black", "Yellow", "Blue", "Purple" selected and 10 more
  runs: BoardScreen.MoreColorsQuick 1247-1264,1268-1272; StyleControls.ColorDot 82-107,111-113; BoardEditor.tap 422-423,428-429,434-435,446-449; BoardScreen.ShapeButton 908-912,920-921
- double_tap (target="b2"): it draws a box around b2; it shows "Red", "Black", "Yellow", "Blue", "Purple" selected and 10 more
  runs: BoardScreen.MoreColorsQuick 1247-1264,1268-1272; StyleControls.ColorDot 82-107,111-113; BoardEditor.tap 422-423,428-429,434-435,446-449; BoardScreen.ShapeButton 908-912,920-921
- long_press (target="b2"): it draws a box around b2; it shows "Red", "Black", "Yellow", "Blue", "Purple" selected and 10 more
  runs: BoardEditor.longPress 462-467; BoardCanvas.waitForAllUp 146-150; BoardCanvas.BoardCanvas 67,71,76-77; BoardScreen.MoreColorsQuick 1247-1264,1268-1272
- tap (target="s1"): it draws a box around s1; it shows "Red", "Black", "Yellow" selected, "Blue", "Purple" and 9 more
  runs: BoardScreen.MoreColorsQuick 1247-1264,1268-1272; StyleControls.ColorDot 82-107,111-113; BoardEditor.tap 422-423,428-429,434-435,446-449; Item.Item 213
- tap (target="s1") > drag (target="s1", from="bottom right", dx=40, dy=0): saved size of s1: it gets wider (120 -> 160)
  runs: ItemDrawing.stickyFont 137-143,146-147; Item.resizeCorner 472-480,485,491-493; BoardEditor.handleAt 403-407,412-416; BoardEditor.dragTo 526-529,539-541,603
- tap (target="s1") > drag (target="s1", from="bottom right", dx=-30, dy=0): saved size of s1: it gets narrower (120 -> 90)
  runs: ItemDrawing.stickyFont 137-143,146-147; Item.resizeCorner 472-480,485,491-493; BoardEditor.handleAt 403-407,412-416; BoardEditor.dragTo 526-529,539-541,603
- tap (target="s1") > drag (target="s1", from="bottom right", dx=40, dy=40): saved size of s1: it gets wider (120 -> 160) and taller (100 -> 140), same proportions
  runs: ItemDrawing.stickyFont 137-143,146-147; Item.resizeCorner 472-480,485,491-493; BoardEditor.handleAt 403-407,412-416; BoardEditor.dragTo 526-529,539-541,603
- double_tap (target="s1"): it draws a box around s1; it shows holds "Sample note", "Done"
  runs: BoardScreen.DoneTyping 578-584,587-595; BoardEditor.startEditing 797-809; BoardScreen.EditOverlay 515-542,546-554; BoardEditor.keepTypingInView 208-231
- long_press (target="s1"): it draws a box around s1; it shows "Red", "Black", "Yellow" selected, "Blue", "Purple" and 9 more
  runs: BoardEditor.longPress 462-467; BoardCanvas.waitForAllUp 146-150; BoardScreen.MoreColorsQuick 1247-1264,1268-1272; BoardCanvas.BoardCanvas 71,76-77
- tap (target="t1"): it draws a box around t1; it shows "Red" selected, "Black", "Yellow", "Blue", "Purple" and 9 more
  runs: BoardScreen.MoreColorsQuick 1247-1264,1268-1272; StyleControls.ColorDot 82-107,111-113; BoardEditor.tap 422-423,428-429,434-435,446-449; Item.Item 215
- tap (target="t1") > drag (target="t1", from="bottom right", dx=40, dy=0): it draws a box around t1; saved size of t1: it gets wider (150 -> 190), as tall as its words need (2 lines); the letters of t1 get bigger (22 -> 27.9)
  runs: Item.resizeCorner 472-484,491-493; BoardEditor.fitText 776-781; BoardEditor.handleAt 403-407,412-416; ItemDrawing.of 130
- tap (target="t1") > drag (target="t1", from="bottom right", dx=-30, dy=0): saved size of t1: it gets narrower (150 -> 120), as tall as its words need (2 lines); the letters of t1 get smaller (22 -> 17.6)
  runs: Item.resizeCorner 472-484,491-493; BoardEditor.fitText 776-781; BoardEditor.handleAt 403-407,412-416; ItemDrawing.of 130
- tap (target="t1") > drag (target="t1", from="bottom right", dx=40, dy=40): saved size of t1: it gets wider (150 -> 214), as tall as its words need (2 lines); the letters of t1 get bigger (22 -> 31.4)
  runs: Item.resizeCorner 472-484,491-493; BoardEditor.fitText 776-781; BoardEditor.handleAt 403-407,412-416; ItemDrawing.of 130
- double_tap (target="t1"): it shows holds "Hello Cudo board", "Done"
  runs: BoardScreen.DoneTyping 578-584,587-595; BoardEditor.startEditing 797-809; BoardScreen.EditOverlay 515-542,546-554; BoardEditor.keepTypingInView 208-231
- long_press (target="t1"): it draws a box around t1; it shows "Red" selected, "Black", "Yellow", "Blue", "Purple" and 9 more
  runs: BoardEditor.longPress 462-467; BoardCanvas.waitForAllUp 146-150; BoardCanvas.BoardCanvas 67,71,76-77; BoardScreen.MoreColorsQuick 1247-1264,1268-1272
- tap (target="p1"): it draws a box around p1; it shows "Crop photo", "Export photo", "Style", "Select more", "Arrange" and 3 more
  runs: BoardEditor.tap 422-423,428-429,434-435,446-449; BoardScreen.SelectionControls 1080,1088-1090; BoardScreen.SelectMoreButton 1142-1148; BoardScreen.ArrangeButton 1154-1158,1167
- tap (target="p1") > drag (target="p1", from="bottom right", dx=-30, dy=0): nothing that can be seen
  runs: Item.resizeCorner 472-480,485-493; BoardEditor.handleAt 403-407,412-416; BoardEditor.dragTo 526-529,539-541,603; BoardCanvas.BoardCanvas 67,81-84,89-97
- double_tap (target="p1"): it draws a box around p1; it shows "Crop photo", "Export photo", "Style", "Select more", "Arrange" and 3 more
  runs: BoardEditor.tap 422-423,428-429,434-435,446-449; BoardScreen.SelectionControls 1080,1088-1090; BoardScreen.SelectMoreButton 1142-1148; BoardScreen.ArrangeButton 1154-1158,1167
- long_press (target="p1"): it draws a box around p1; it shows "Crop photo", "Export photo", "Style", "Select more", "Arrange" and 3 more
  runs: BoardEditor.longPress 462-467; BoardCanvas.waitForAllUp 146-150; BoardCanvas.BoardCanvas 67,71,76-77; BoardScreen.SelectionControls 1080,1088-1090
- tap (target="f1") > tap (target="Red"): saved items[f1].fillArgb: 1 -> 4293934654; it shows "Red" selected, "White"
  runs: StyleControls.ColorDot 82-107,111-113; Item.withMainColor 221,227-228; BoardEditor.restyle 1057-1059; BoardEditor.change 292-294
- tap (target="f1") > tap (target="Red") > tap (target="p1"): it shows "Crop photo", "Export photo" (the same with 6 more)
  runs: BoardEditor.tap 422-423,428-429,434-435,446-449; BoardScreen.SelectionControls 1080,1088-1090; BoardEditor.frameCornerAt 351-357
- tap (target="f1") > tap (target="Black"): saved items[f1].fillArgb: 1 -> 4280032041; it shows "Black" selected, "White"
  runs: StyleControls.ColorDot 82-107,111-113; Item.withMainColor 221,227-228; BoardEditor.restyle 1057-1059; BoardEditor.change 292-294
- tap (target="f1") > tap (target="Yellow"): saved items[f1].fillArgb: 1 -> 4294959206; it shows "Yellow" selected, "White"
  runs: StyleControls.ColorDot 82-107,111-113; Item.withMainColor 221,227-228; BoardEditor.restyle 1057-1059; BoardEditor.change 292-294
- tap (target="f1") > tap (target="Blue"): saved items[f1].fillArgb: 1 -> 4282027519; it shows "Blue" selected, "White"
  runs: StyleControls.ColorDot 82-107,111-113; Item.withMainColor 221,227-228; BoardEditor.restyle 1057-1059; BoardEditor.change 292-294
- tap (target="f1") > tap (target="Purple"): saved items[f1].fillArgb: 1 -> 4286340351; it shows "Purple" selected, "White"
  runs: StyleControls.ColorDot 82-107,111-113; Item.withMainColor 221,227-228; BoardEditor.restyle 1057-1059; BoardEditor.change 292-294
- tap (target="f1") > tap (target="White"): saved items[f1].fillArgb: 1 -> 4294967295
  runs: Item.withMainColor 221,227-228; BoardEditor.restyle 1057-1059; BoardEditor.change 292-294; BoardScreen.SelectionControls 1091-1095,1105
- tap (target="f1") > tap (target="More colors"): it shows "Pick a color", "Shade", "Hue", "Hex" holds "#FFFFFF", "Cancel" and 1 more
  runs: StyleControls.ColorPickerDialog 206-216,224-236,251,258-264; BoardScreen.SelectionControls 1071-1074,1091-1095,1105; Item.hex 598; ItemDrawing.drawSelection 503-511
- tap (target="f1") > tap (target="More colors") > tap (target="p1"): it shows "Move. Tap to switch" selected, "Frame. Tap to pick a screen size", "Sticky note", "Text", "Box. Tap to pick a shape" and 3 more (the same with 4 more)
  runs: BoardEditor.back 1262-1263,1267,1271,1276-1278; BoardScreen.ToolBar 752-769,776-784; BoardScreen.PointerButton 791-802,811-812; BoardScreen.LineToolButton 816-827,836-837
- tap (target="f1") > tap (target="Name frame"): it shows "Name frame", "Name" holds "Frame 1", "Cancel", "Save"
  runs: BoardScreen.SelectionControls 1091-1099,1103; Components.RenameDialog 55-83; BoardStore.cleanName 204; ItemDrawing.drawSelection 503-511
- tap (target="f1") > tap (target="Style"): it shows "Close sheet", "Sample Board", "100%" "Zoom 100 percent", "Back to boards", "Undo" disabled and 54 more
  runs: StyleControls.StyleControls 386-389,400-410,421-429,432-438; StyleControls.ColorDot 82-108,111-113; StyleControls.AutoDot 141-167; StyleControls.MoreColorsDot 118-137
- tap (target="f1") > tap (target="Select more"): it shows "Tap items to add or remove them", "Select more" selected
  runs: BoardScreen.TopNotes 614-618,621-628; Components.Chrome 34-47; ItemDrawing.drawSelection 503-511; BoardScreen.SelectMoreButton 1142-1148
- tap (target="f1") > tap (target="Select more") > tap (target="p1"): it shows "Align", "Delete" gets bigger (21x54 -> 45x54), "2 picked"
  runs: BoardScreen.GroupControls 1215-1231,1234-1243; BoardEditor.tap 422-423,428-429,434-435,446-452; BoardScreen.AlignButton 1172-1176,1194-1195; ItemDrawing.drawGroupBox 517-524
- tap (target="f1") > tap (target="Arrange"): it shows "Bring to front", "Bring forward", "Send backward" disabled, "Send to back" disabled
  runs: BoardScreen.ArrangeButton 1154-1167; BoardEditor.canBringForward 1123-1126; BoardEditor.canSendBackward 1131-1134; BoardScreen.MenuRow 1198-1210
- tap (target="f1") > tap (target="Duplicate"): it draws a box around 524f9c; saved items[524f9c] is new: kind="Frame", title="Frame 1", x=24, y=-146, w=240, h=150, fontSize=24
  runs: BoardEditor.duplicate 1139-1167,1170-1173; BoardEditor.frameContents 330-336; BoardEditor.carriedBy 341-346; Item.covers 322-325
- tap (target="b1") > tap (target="Change shape"): it shows "Box" "In use" selected, "Circle", "Diamond", "Triangle"
  runs: BoardScreen.ShapeButton 908-914,919-921; BoardScreen.PointerRow 976-995; BoardScreen.shapeIcon 857-862; ToolIcons.Diamond 108
- tap (target="b1") > tap (target="Outline box"): saved items[b1].fillArgb: 1 -> 0; saved items[b1].strokeArgb: 1 -> 4282027519; saved items[b1].strokeWidth: -1 -> 4; it shows "Outline box" selected, "Filled box"
  runs: Item.asOutline 233-237; Item.borderWidthOr 230; BoardEditor.setFilled 1029; BoardEditor.restyle 1057-1059
- tap (target="b1") > tap (target="Outline box") > tap (target="p1"): it shows "Crop photo", "Export photo", "Lock" gets bigger (21x54 -> 46x54), "Delete" (the same with 1 more)
  runs: BoardEditor.tap 422-423,428-429,434-435,446-449; BoardScreen.SelectionControls 1080,1088-1090; BoardEditor.frameCornerAt 351-357
- tap (target="b1") > tap (target="Filled box"): nothing that can be seen
  runs: Item.asFilled 240,243; BoardEditor.setFilled 1029; BoardEditor.restyle 1057-1059; BoardEditor.change 292-294
- tap (target="b1") > tap (target="Lock"): saved items[b1].locked: false -> true; it shows "Unlock", "Locked. Unlock to move or change it."
  runs: BoardScreen.SelectionControls 1080,1119-1125; BoardEditor.toggleLock 1084-1089; ItemDrawing.drawSelection 482-487; ToolIcons.Unlock 227
- tap (target="b1") > tap (target="Lock") > tap (target="p1"): it draws a box around p1; it shows "Crop photo", "Export photo", "Style", "Arrange", "Duplicate" and 2 more
  runs: BoardEditor.tap 422-423,428-429,434-435,446-449; BoardScreen.SelectionControls 1080,1088-1090; BoardScreen.SelectMoreButton 1142-1148; BoardScreen.ArrangeButton 1154-1158,1167
- tap (target="s1") > tap (target="Edit text"): it shows holds "Sample note", "Done"
  runs: BoardScreen.DoneTyping 578-584,587-595; BoardEditor.startEditing 797-809; BoardScreen.EditOverlay 515-542,546-554; BoardEditor.keepTypingInView 208-231
- tap (target="s1") > tap (target="Edit text") > tap (target="p1"): it shows "Move. Tap to switch" selected, "Frame. Tap to pick a screen size", "Sticky note", "Text", "Box. Tap to pick a shape" and 3 more (the same with 3 more)
  runs: BoardEditor.finishEditing 818-826; BoardScreen.ToolBar 752-769,776-784; BoardEditor.restoreViewAfterTyping 239-244; BoardEditor.tap 422-426
- tap (target="p1") > tap (target="Crop photo"): it shows "Drag a corner or edge to crop. Drag inside to move it.", "Cancel crop", "Show the whole photo", "Done" "Done cropping"
  runs: BoardScreen.CropBar 633-655; BoardEditor.startCrop 945-953; BoardEditor.showWhilePicture 957-963; BoardScreen.BoardScreen 299-302,431
- tap (target="p1") > tap (target="Crop photo") > tap (target="t1"): nothing that can be seen
  runs: ItemDrawing.drawCropFrame 459-471; BoardEditor.cropHandles 993-1000; BoardCanvas.BoardCanvas 64-65,74,114-115; ItemDrawing.drawBoard 448-449
- tap (target="Sample Board") > type (target="Name", text=""): it shows "Name" holds "", "Save" disabled
  runs: Components.RenameDialog 55-83; BoardStore.cleanName 204
- tap (target="Sample Board") > type (target="Name", text="Quite another name"): it shows "Name" holds "Quite another name"
  runs: Components.RenameDialog 55-83; BoardStore.cleanName 204
- tap (target="Sample Board") > type (target="Name", text="Quite another name") > tap (target="Save"): saved name: "Sample Board" -> "Quite another name"; it shows "Quite another name"
  runs: BoardScreen.BoardScreen 448-454,506-508; BoardScreen.TopBar 689-694,697-710,728-729,732-740; BoardStore.rename 119-124; CudoApp.rename 79-83
- double_tap (target="s1") > type (target="Sample note", text=""): saved items[s1].text: "Sample note" -> ""; it shows holds ""
  runs: BoardScreen.EditOverlay 515-554; BoardEditor.keepTypingInView 208-231; BoardEditor.setText 812-815; ItemDrawing.stickyFont 137-143,146-147
- double_tap (target="s1") > type (target="Sample note", text="Quite another name"): saved items[s1].text: "Sample note" -> "Quite another name"; it shows holds "Quite another name"
  runs: BoardScreen.EditOverlay 515-554; BoardEditor.keepTypingInView 208-231; BoardEditor.setText 812-815; ItemDrawing.stickyFont 137-143,146-147
- double_tap (target="t1") > type (target="Hello Cudo board", text=""): saved size of t1: it gets less tall (36 -> 25); saved items[t1].text: "Hello Cudo board" -> ""; it shows holds ""
  runs: BoardScreen.EditOverlay 515-554; BoardEditor.keepTypingInView 208-231; BoardEditor.setText 812-815; BoardEditor.fitText 776-781
- double_tap (target="t1") > type (target="Hello Cudo board", text="") > tap (target="p1"): saved items[t1] is gone; it shows "Move. Tap to switch" selected, "Frame. Tap to pick a screen size", "Sticky note", "Text", "Box. Tap to pick a shape" and 3 more
  runs: BoardEditor.finishEditing 818-826; BoardScreen.ToolBar 752-769,776-784; BoardEditor.restoreViewAfterTyping 239-244; BoardEditor.tap 422-426
- double_tap (target="t1") > type (target="Hello Cudo board", text="Quite another name"): saved size of t1: it gets taller (36 -> 53); saved items[t1].text: "Hello Cudo board" -> "Quite another name"; it shows holds "Quite another name"
  runs: BoardScreen.EditOverlay 515-554; BoardEditor.keepTypingInView 208-231; BoardEditor.setText 812-815; BoardEditor.fitText 776-781
- tap (target="f1") > tap (target="More colors") > type (target="Hex", text=""): it shows "Hex" holds ""
  runs: StyleControls.ColorPickerDialog 206-207,210-216,224-236,251; Item.parseHex 602-603; ItemDrawing.drawSelection 503-511
- tap (target="f1") > tap (target="More colors") > type (target="Hex", text="") > tap (target="Use color"): saved items[f1].fillArgb: 1 -> 4294967295 (the same with 1 more)
  runs: BoardScreen.SelectionControls 1075-1077,1091-1095,1105; Item.withMainColor 221,227-228; StyleControls.ColorPickerDialog 306; BoardEditor.restyle 1057-1059
- tap (target="f1") > tap (target="More colors") > type (target="Hex", text="Quite another name"): it shows "Hex" holds "Quite a"
  runs: StyleControls.ColorPickerDialog 206-207,210-216,224-236,251; Item.parseHex 602-603; ItemDrawing.drawSelection 503-511
