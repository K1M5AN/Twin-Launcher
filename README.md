<img width="900" height="600" alt="Untitled-1" src="https://github.com/user-attachments/assets/5241fe66-8ccf-4c16-9a7a-c55176c3e921" />


# Twin Launcher — light dual-screen game launcher for the AYN Thor

A small home screen for the Thor's two screens. It plays the ROMs in the folders you add, detects your
emulators and starts games with one press. Your Android apps are one press away behind **•••**.
A monitor on USB-C doesn't take the bottom screen's place when Android marks it as a monitor: Twin stays on the
built-in screen (and with that one turned off, Twin uses the top screen only).

It uses no extra libraries: the whole app is plain Android + Kotlin, everything is drawn in code, and
nothing is downloaded from the internet. The APK stays tiny and runs well on the Thor Lite too.

It stays quick with the fancy looks too. Backgrounds (stars, parchment, paper hills …) and the grid's tiles are
drawn once and kept on the graphics chip, so sliding the grid only moves a ready picture. While bubbles rise or a
cursor blinks, only that small part is drawn again, not the whole screen. The top screen isn't redrawn
for every tile picture that loads on the bottom screen.

## What's new

- **1.2.7** – **Twin keyboard** changes keys like Android's own keyboard. At the bottom left: **?123** in ABC, and in ?123
  **ABC** (back to the letters) and **=\\<** (a second page of signs: ~ | € £ ° { } [ ] < > …). Esc and Tab are on the PC
  keys, which stay as they were. See [Twin keyboard](#twin-keyboard).
- **1.2.6** – **Windows games no longer close by themselves** (GameNative, Winlator, GameHub …). Android counted Twin's bottom
  screen as more important than the game after a touch on it, so when memory ran out it closed the game. Now a plain
  black screen (its own tiny process) covers the bottom screen while you play, the rest of Twin goes to the
  background, and the game stays the app in front. See [Windows games](#windows-games-winlator--co).
  - **Twin keyboard on / off**: one switch (Settings → Home & system → Keyboard). Off: its button leaves the dock and
    text boxes get your other keyboard.
  - **Now playing fills the whole bottom screen** on devices whose bottom screen has another shape than the Thor's (4:3, like
    the Retroid Pocket Duo's …): no black bars at the sides any more, also in its editor. On the Thor nothing changes.
  - **Twin makes itself small** while a game or app is on the top screen, and choosing the game that's already running
    asks before it starts it over.
  - **Controller:** the ring is never cut off, Up / Down goes through a whole list before it leaves it, a picture's ✕ is
    only reached from its own picture, and after a touch the first button only shows the ring. **Y → Move** goes one
    cell at a time past a Clock or a bigger tile. Text boxes, sliders and questions work with the controller and open on
    the screen you use. Now playing's **START** menu edits a text, changes a picture or removes something.
  - **Smoother:** Settings, the options card, picture lists, long menus and the Scroll grid glide after a flick, and the
    charging light moves evenly.
  - **Box art:** a see-through logo no longer hides the game's name (auto-fill tries the next one), and the Box art box
    shows only its own picture. All pinned dock apps show (the icons get a little smaller).
  - **More fixes**, from a check of all of Twin:
    - **Settings titles** can be read in every look (they were white on white in Storybook, Metro map, Postcard …). The
      same goes for the game's name, the clock and the dock's buttons with the **Card** style and a dark background.
    - **Finding games:** PS2 games as .cue + .bin show up, the discs of a .m3u stay hidden also when they are in another
      folder, a .mds / .ccd game shows once, new folders with a dot in their name are noticed, and a folder inside
      another one you added keeps its own system. A folder change while Twin is still looking is no longer missed.
    - **SD card** ready later than Twin, or put back in: its games and pictures come back without a restart.
    - **Full phone:** Twin starts, and a picture that can't be saved no longer replaces the one you had. Moving your
      pictures to another folder moves all of them or none.
    - **After a restart** you are back at the game, or in Favorites, where you were.
    - **Tiles:** changing the tab while a finger holds a tile no longer closes Twin. **Move** works across pages. A Free
      style layout is kept when you try another grid size. Quick double taps start a game once.
    - **Controller:** the volume buttons work in Settings and menus too, L2 / R2 do nothing behind an open menu, and after ✕
      the ring stays next to the row that went.
    - **While you play:** an emulator that opens in steps, or closes right away, no longer mixes up Now playing, the black
      screen and your play time. Time with the device switched off isn't counted.
    - **Clocks** in the LCD, LED and VCR styles work in languages with their own digits (Arabic, Persian …).
    - **RetroAchievements:** Famicom Disk System games are found, and missable achievements are marked again.
    - **Android 16:** Back no longer closes the bottom screen and opens it again each time.
  - **Tested on a real AYN Thor** (every page of Settings, all 15 looks, a Windows game in GameNative), and fixed there:
    - **Twin keyboard:** no white page over the app any more while you type. The app stays in sight, and its text box
      moves above the keys.
    - **Typing during a Windows game:** the keyboard comes by itself in Twin's text boxes, and step 3 (Make it your main
      keyboard) opens Android's list. After that the game is in front again.
    - **Home while a Windows game still starts**, then **A**: it goes on starting (GameNative hung at "Launching game").
    - **Windows games come back** at once when Twin becomes your home screen again (Android hides them from any other app).
    - **Next to a game:** Android's pages and pickers that you open from Settings come up on the bottom screen, not over
      the game.
    - **Logos:** white ones can be read on a light look and black ones on a dark look. The text on **Glass card** can be
      read over bright pictures.
    - **Box art page:** **‹ Back** goes from the SteamGridDB search to the 4 boxes (your own files) by touch too, and a
      black logo shows on a light card.
    - **Settings:** the ring stays in sight after you add a folder and comes back to its row, long questions are shown
      whole, and "Twin is your home screen" shows ✓. RetroAchievements' answer is no longer hidden by the keyboard.
    - **Play Store games → Add** leaves out emulators and Windows game apps, and Emulators no longer lists Windows as
      "None found", or says "No games yet", when your games are Windows shortcuts.
    - **Pictures moved back inside the app:** Twin takes its `.nomedia` file out of the old folder again, so your own
      pictures there show in the Gallery.
    - Turning a system's folder off keeps the game you had selected, and a see-through **Last played** widget shows the
      name once.
- **1.2.5** – **RetroAchievements**, like Cocoon. Sign in once in **Settings → Achievements** with your username and
  Web API key (not your password).
  - **Top screen:** your progress (**12/45**) next to the clock, in the look you use.
  - **Y on a game:** all its achievements with their badges, and which RetroAchievements game it is.
  - **Now playing:** a new **Achievements** widget; tap it while you play for all of them on the bottom screen.
  - Games are found the way your emulator finds them, by the ROM's hash, or else by name.
  - Signed out, nothing of it shows anywhere but Settings. A game without achievements shows nothing.
  - The key is kept encrypted, like the SteamGridDB key. See [RetroAchievements](#retroachievements-your-achievements-like-cocoon).
  - **Twin keyboard**: **Copy**, **Paste** and **Cut** on the top line (Ctrl + C, V, X), and the hide button now
    says **Close**.
  - Also fixed: the SteamGridDB key box can no longer freeze on a screen Android doesn't treat as secure. In the
    SteamGridDB picker, the controller ring round the first game found and the first picture is no longer cut off
    at the top.
- **1.2.4** – Twin keyboard's set-up steps in a new order: 1. Turn it on · 2. Let it open on the bottom screen ·
  3. Make it your main keyboard. The "main keyboard" step works again: Android opens its "Choose keyboard" list only
  for the screen you touched last (the controller goes there too), so Twin now asks from that screen, even when
  Settings is on the other one. The list may open on the top screen; choose Twin keyboard there.
- **1.2.3** – The bottom screen of the two new styles now looks like their first drawings:
  **Terminal** – your games as a list of files, a page at a time, like DIR: NAME, TYPE, PLAYED, FAV, the selected one
  in reverse; down at the bottom `TAP A FILE · A RUN · Y OPTIONS` and the page.
  **Video store** – the tapes side by side on one shelf, spines out: a small picture, the name going down, the system on
  a black band; the selected tape is pulled up with a yellow edge. Black dock with yellow buttons, the filters are
  red and yellow store signs.
  The 1.2.2 looks are still there as **Terminal windows** and **Video store boxes** (Settings → Look & sound → Bottom
  screen). Free style (and a list with widgets) always shows the windows / boxes.
- **1.2.2** – Two new styles, each on both screens, with their own clock look too:
  **Terminal** – green letters on a black screen, like an old PC: `C:\PS2> RUN STARFALL.ISO`, the picture in green,
  the game listed like a file, `PRESS A TO RUN_`; down below every game is a little green window.
  **Video store** – your game as a tape box, its picture on an old TV, a VCR that counts your play time and
  **▶ PLAY**; down below the games are tapes on wooden shelves. (Settings → Look & sound → Top screen.)
- **1.2.1** – **Twin keyboard** (see [below](#twin-keyboard)): Twin's own keyboard. As your main keyboard it opens on
  the lower half of the bottom screen when you tap a text box in any app, on either screen, so it never covers the
  app on top. For a game with no text box (a name to type in a Windows game), the new **keyboard button in the
  dock** (between ••• and the gear) opens it; the keys go to the game like a USB keyboard's. ABC, ?123 and PC keys
  (F1–F12, Esc, Tab, arrows, Ctrl, Alt, Alt + Enter …), and the Thor's buttons work it. Set it up once in
  Settings → Home & system → Keyboard (3 steps).
- **1.2.0** – 3DS: Azahar's compressed games (**.zcci**, .zcxi, .z3dsx) and its .bcci / .bcxi files show up as
  3DS games. 3DS install files (.cia, .zcia, .bcia) are hidden: Twin can't start them – install them in Azahar
  (an update or DLC installed there works for the game you start from Twin).
  Apps made from Azahar (**Azahar RF** and other forks) are found as 3DS emulators.
  Fix: **Y → Emulator** on a game now changes the emulator for that game only, not for every game of its system.
- **1.1.9** – Fixes. If Android stopped Twin while you played (low memory, a crash, an update of Twin), Twin could
  still come back over the app on the bottom screen: 1.1.7's fix only worked when the bottom screen came back first.
  Now Twin always remembers which screens are in use (until the Thor restarts). And web pages from Twin (About,
  Check for updates …) open on the bottom screen while a game is on the top one, instead of covering the game.
- **1.1.8** – **Check for updates** in Settings → About: Twin asks GitHub only when you tap it, never on its own.
  If a newer version is out, a tap opens its page on GitHub to download the APK (see below).
- **1.1.7** – Fix: a game on the top screen and an app on the bottom screen could both close at once (looked like a
  crash). When Android stopped Twin to free memory, it also closed the emulator reading the game through Twin, and
  Twin came back over the app. Now the game keeps running and Twin leaves the app where it is.
- **1.1.6** – Fix: with Now playing off, starting a game no longer drops the dock's app icons while the bottom screen
  still shows them.
- **1.1.5** – Starting a game clears Twin's pictures from memory (like NeoStation), so the game gets that memory.
- **1.1.4** – Smoother with games and apps: box-art scraping pauses while a game or app is on the top screen and runs
  at low priority; Twin gives memory back when Android runs low during a game; Now playing's pictures load at low
  priority; under Now playing, the bottom screen's look isn't painted for nothing.
- **1.1.3** – Edit in Scroll / Pages: moving a game with the D-pad goes one cell at a time, over a Clock or other
  widget, and the widgets no longer jump around while games pass them (dragging with a finger lands exactly on the cell).
- **1.1.2** – Twin's short messages show on Twin's own screen, never over a game or app on the other one.
- **1.1.1** – **Change a game's name** (Y → Change name), see below.

## What you get (3DS style)

**Top screen: the selected game, big** (fifteen looks, in Settings → Look & sound → Top screen)
- **Showcase** (default, like a console game page): dark and cinematic (Light and OLED too, see Theme). A soft, blurred copy of the game's
  art fills the screen. The sharp background picture runs across the top at its own shape (nothing is cut) and fades
  into that blur. Box art is on the left. Logo, system, emulator and **Ⓐ Launch** are on the right in white.
  The bottom screen turns dark to match. Behind the grid it shows the same game's art, blurred and very dark,
  so both screens change together.
- **Play time** next to the Launch button (like NeoStation): total time played and when you last played
  ("2 h 15 min · Last played yesterday"). The clock runs from when the game opens until the launcher is back on the
  top screen. Time with the screen off doesn't count, and starts shorter than 10 seconds don't count.
  **Real play time (optional):** Settings → Games & folders → **Real play time** → Tap to allow opens Android's *Usage access* page.
  Once Twin is allowed there, the time the emulator was really on screen is used instead of the timer (it keeps working
  when Android closed the launcher while you played). Without the permission, or when Android has nothing for that
  emulator, Twin keeps using its own timer. Only the emulator Twin just opened is looked at, and nothing leaves the phone.
- When you start a game, the **Launch** button animates: it squeezes in, pops out with a glow and two rippling rings,
  then the Ⓐ turns into a spinner until the game is on screen. The game opens about 0.4 s after you press.
- **Glass card**: the game's background picture fills the whole screen, and a frosted-glass card at the bottom left
  holds the cover, name, system · emulator, **Ⓐ Launch** and play time. Always dark, like Showcase.
  Long names are always shown in full (smaller, or on two lines).
- **Departure board**: an airport flip board. "DEPARTURES" and the clock across the top, then four rows of
  split-flap letters: **NOW** = the selected game (yellow), then the next games in the grid. Columns: time · game ·
  system · status. Status is **PRESS A**, **NO EMU** (no emulator found), **NEW** (never played), **ON TIME**
  (played in the last 30 days) or **DELAYED** (not played for a while); folders show how many games they hold.
  When you move, the letters flip to the new game column by column. Names are never cut: long ones flip
  through in pieces (all rows together), and SYSTEM is wide enough for "SWITCH".
  Underneath: the game's picture, **GATE** = the emulator, **FLOWN** = play time · trips · last played, and
  **▶ PRESS A TO BOARD** (tap it, or press A; it blinks **BOARDING…** while the game starts).
  The button hints at the bottom turn into flap cells too.
- **Galaxy**: deep space with stars and soft nebulas (one in the game's system color). Your game is a big planet with
  a ring, its square art on it (the whole picture shows; box art if it has no square one), and the next two games are
  small moons on its orbit. On the left: the name,
  "PLANET PS2 · ORBIT NETHERSX2", time in orbit (play time) and **Ⓐ Land**.
- **Underwater**: deep blue water with light rays, seaweed and bubbles that rise for a few seconds after you move.
  The game is seen through a brass porthole, showing its square art (the whole picture; box art if it has no square one). On the left: name, system · emulator, "Dived 2 h 15 min · 7 dives",
  and a bubble button **Ⓐ Dive in**.
- **Storybook**: an open book on a wooden desk. Left page: the game's box art as a plate ("Plate VII — PlayStation 2"),
  never the wide background picture.
  Right page: "CHAPTER VII" (its place in the grid), the name, and a short story of your play time with a big red
  first letter ("Once upon a time, on the PlayStation 2, this tale was played for 2 h 15 min…"), then
  **Press A to turn the page →**. A red ribbon marks the page.
- **Treasure map**: old parchment with burnt edges, faint coastlines and a compass rose. The game's picture is framed
  on the map, a red dotted route leads to an X on it, and the left side reads "~ the PlayStation 2 isles · NetherSX2
  bay ~" and "Voyage logged: 2 h 15 min · 7 trips". A red wax seal with A: **Set sail** (the route's dashes march
  while the game starts).
- **Paper cut-out**: a warm sky, a paper sun and four layers of paper hills, each with a soft shadow. The game's
  picture sits on a white paper card (a little tilted), and another card holds the name, system · emulator, the
  coral **Ⓐ Launch** tag and play time.
- **Secret file**: a classified case file on a dark desk ("CASE FILE 007" = its place in the grid). A typed sheet lists
  SUBJECT / PLATFORM / HANDLER (the emulator) / TIME LOGGED / SESSIONS / LAST SEEN with blacked-out notes; the picture
  is a paper-clipped photo, with a red CLASSIFIED stamp and a coffee ring. **> PRESS A TO OPEN FILE_** (the cursor
  blinks for a few seconds after you move).
- **Metro map**: a subway map where four lines meet at the big interchange = your game; the stations around it are
  named after the games before and after it in the grid. A station board shows the picture, the system as a line
  badge, "Platform NetherSX2 · travelled 2 h 15 min", and **(A) Board →**.
- **Kawaii pastel**: pink polka dots with stars and hearts, the picture as a tilted sticker, the name in lavender
  sticker letters, pastel pills (system · emulator · play time) and **Ⓐ Let's play ♡**.
- **Postcard**: an airmail postcard on a desk. The picture side is just the game's picture (so its own logo stays
  readable). The writing side says "Greetings from" + the name in big retro letters, has a stamp (the cover) with a
  postmark (emulator and play time) pressed onto its corner, a note ("Spent 2 h 15 min here on 7 trips. Wish you
  were here! — last visit: yesterday"), and **(A) Visit ✈**.
- **Terminal**: green letters on a black screen, like an old PC (VT323 letters). The command that starts the game types
  itself in as you move (`C:\PS2> RUN STARFALL.ISO`: the system's folder, the name in 8 letters, the file type); the
  picture shows in green in a double-lined box with the short name in its top line; beside it **[ GAME INFO ]** lists
  NAME, SYSTEM, EMULATOR (NONE - PRESS Y in amber when there's none), PLAYED, RUNS, LAST, FAVORITE and FILE. A folder
  is `CD PS2` with its number of files. **`PRESS A TO RUN_`** (the cursor blinks for a few seconds after you move).
  The clock strip and the button hints are green letters too (the A key in reverse).
  On the bottom screen the games are a list of files, a page at a time (like DIR): NAME (STARFALL_RANGERS.ISO), TYPE
  (PS2, ANDROID, `<DIR>` for a folder, APP), PLAYED (12 H 40 M; a folder: its number of files) and FAV (*), with the
  column names on a dark green band; the selected file is in reverse (only a green edge while you're on the dock or
  the filters, amber while you move it). Up / down go on to the next page and back, left / right jump a page; swipe
  for the next page. At the bottom: `TAP A FILE · A RUN · Y OPTIONS` and the page (PAGE 1/3). Game grid size sets
  the lines on a page (Big 7, Normal 10, Compact 12, Many 14); Scroll shows pages too. **Terminal windows** (Settings
  → Bottom screen) shows every game as a little green window with its short name on top (STARFALL.ISO) instead.
  The filter in use is in reverse (dark on green). Light: dark green on pale green paper; OLED: pure black.
- **Video store**: an old video store. On the left the game's tape box: TWIN VIDEO on top, its box art as the cover,
  the name (or its logo) on a strip in the system's color with system · play time, a round sticker with the system,
  and **NEW RELEASE** (never played) or **★ STAFF PICK** (a favorite). On the right an old TV shows the game's picture
  with PLAY ▶ · SP · CH 07 on the screen; under it play time, last played and the emulator ("player"); then a VCR: the
  tape's label (the file name), a red LED counter with the time you played (12:40 = 12 h 40 min) and **▶ PLAY**.
  Tall capitals (Bebas Neue) in the clock strip and the hints. On the bottom screen the tapes stand side by side on
  one shelf, spines out, in front of a wooden wall: a small picture on top, the name going down the spine, the
  system in yellow on a black band (a folder: its number of tapes); each spine has its system's color, a little
  lighter or darker for each game. The selected tape is pulled up with a yellow edge. At the bottom: ▶ its name and
  TAP A TAPE · A TO PLAY (which tape of how many, when they don't all fit). Black dock with yellow buttons; the
  filters are store signs (the one in use red, the others yellow). Game grid size sets the tapes on a page (Big 7,
  Normal 10, Compact 12, Many 14). **Video store boxes** (Settings → Bottom screen) shows tape boxes standing on
  wooden shelves instead, their system on a label strip, the selected one pulled out with a yellow edge (it doesn't
  grow, so the shelves stay straight), black store signs and a shelf dock with VCR buttons.
  Light: a pale store (red where the dark store has yellow); OLED: black walls.
- On the light styles (Treasure map, Paper cut-out, Metro map, Kawaii pastel, Postcard) the clock strip turns dark
  so it stays readable. Terminal and Video store have their own clock strip and hints (solid, no shadow).
- In every themed style the game's name is always shown in full and stands still: as it is if it fits, a little
  smaller if it's long, on two smaller lines if it's very long. It never takes more room than one normal line, so
  nothing around it moves, and the text above the Launch button always has its own place (nothing sits under it).
- Every style's Launch spot can be tapped as well as pressing A, and shows that it's starting (BOARDING…, Landing…,
  Diving…, Turning the page…, Setting sail…, Starting…, OPENING FILE…, Boarding…, Here we go! ♡, Off we go! ✈,
  LOADING…, PLAYING).
- **Card**: everything inside one rounded card, with the background picture darkened behind it.
- Clock, battery, and the current filter (**All games / Favorites**). Use **L / R** to switch.
- Status icons next to the battery, updated the moment something changes:
  - **Charging**: a white ⚡ in the battery and the fill turns green; a light sweeps through it for a few seconds after
    you plug in (and when the home screen shows again), then it stays still (no drawing for hours while it charges).
    Full on the charger: green with the ⚡, no sweep. Low (15 % or less): red.
  - **Wi-Fi**: bars for the signal (it pops once when it connects). On but not connected: faded bars with a small
    "!", standing still. Off: no icon.
  - **Bluetooth**: the Bluetooth sign while it's on; with a dot on each side when headphones / a speaker are connected.
  - **Airplane mode**: a plane while it's on.
  - Bluetooth and airplane mode pop for a moment when they turn on or off, Wi-Fi when it connects, the battery when
    you plug in or out. The moving parts only run while the launcher is on screen.

**Bottom screen: dock + touch grid with ALL your games together**
- **Dock** (top row, like the 3DS): your pinned apps, then **•••** (all Android apps) and **⚙ Options**.
- **••• Apps** lists every app on the Thor that can be opened, also the ones that only have a TV-style start screen
  (some emulators, players and tools ship like that). Choose which ones show: **Settings → Home & system → Choose
  which apps show** (tap an app to show / hide it, or **Hide all apps** and pick the few you want), or press **Y** on an
  app in ••• → **Hide from •••**. Hidden apps still open from the dock and Favorites.
  - Tap an icon to open it. Hold + drag to reorder. Hold + let go to get **Remove from dock / App info**.
  - **+** opens your apps; hold an app and choose **Pin to dock** (up to 8).
  - First start: Settings, Play Store and your browser are pinned for you (if installed).
- **Game grid size** (Settings → Look & sound): **Big 2 × 3**, **Normal 3 × 4**, **Compact 3 × 5** or **Many 4 × 6**
  games per page on the bottom screen, as big as they fit.
- **Filters**: **All · ★ Favorites**, and **Sort: A–Z / System / My order** on All games.
  Favorites only shows once it has a game or app in it. Turn it off in **Settings → Games & folders → Filters**;
  off (or empty), "All games" is the only list, so the filter name, the chips and the L / R hint don't show on the
  top screen. The bottom screen always keeps its row with **All** and **Sort**.
- **Hidden games** (Y → Hide this game): **Settings → Games & folders → Hidden games** lists them with their
  pictures. Tap one to show it again (tap again to hide it), or **Show all of them**.
- **Grid**: every game from every system, with a small badge (GBA, PS1, NDS…) on each.
  - Tap a game to select it, tap again to play.
  - **Pages** (default): the games come in pages (12 per page on the bottom screen) with dots underneath.
    Swipe left / right to flip a page; the D-pad flips pages by itself when you go past the edge.
    Holding a tile at the screen edge while moving it flips the page too.
    Prefer one long strip? **Settings → Look & sound → Game grid → Scroll**.
  - **Free style** (Settings → Look & sound → Game grid → **Free style (Scroll)** or **Free style (Pages)**): put tiles anywhere and make them
    1×1, 2×1, 1×2 or 2×2 (a 1×2 tile shows the tall grid / box art, a 2×1 tile the background), and add widgets
    (Clock, Last played). Hold a tile and drag it, or press **Edit** / **Y → Edit layout**;
    with the controller: **A** pick up / drop, **X** size, **SELECT** add widget / pages (on a widget: its transparency; on a Clock: its look),
    **L R** page, **Y** done.
    Each Free style keeps its own layout per screen and per list (All games, a system folder, Favorites, Apps).
    **Square pictures only** (Settings → Look & sound): On = every tile keeps its square picture, whatever its size;
    Off (default) = a 1×2 tile shows the tall grid (box art) and a 2×1 tile the background.
  - **Edit in Scroll and Pages** (the **Edit** chip, **Y → Edit layout**, or hold a widget): **+ Widget** puts a Clock or
    Last played widget right after the selected tile; **X** or the **◢** corner resizes any tile, games too (1×2 = tall grid,
    2×1 = background); drag a widget to move it, hold a game and drag it to reorder; **✕** removes a widget; **Done** /
    **Y** ends it. The games keep their order and flow around. Scroll and Pages share one layout per screen and per list.
    Moving a game (**A** pick up, D-pad, **A** drop): each press moves it one cell that way, and over a widget in the
    way (Down from above a Clock puts it right under the Clock). Widgets stay where they are while games move past them
    (a game made bigger than 1×1 can still shift them). **L1 / R1**: the same cell on the page before / after.
  - **Widgets**: outside Edit the ring skips the Clock (a tap shows the time); Last played is like a game (A launches it), and every top-screen style shows its game (the games
    around it, a chapter or case-file number: from that game's place in the list).
    Nothing played yet: it shows a game picked at random ("Random game"); once you play one, it shows the last one you played.
    In Edit, select a widget, then the half-circle chip or **SELECT**: its background **transparency**, 0 % (solid) to
    100 % (only its text).
  - **Clock look** (in Edit, select a Clock, then **SELECT** or the **Look** chip; or hold it → Clock style / Clock font):
    - **Style**: **Plain** (as before, the default), **Match the top screen** (it changes with the top style: 1–15), or one of 22:
      1 Showcase, 2 Card, 3 Glass card, 4 Departure board, 5 Galaxy, 6 Underwater, 7 Storybook, 8 Treasure map,
      9 Paper cut-out, 10 Secret file, 11 Metro map, 12 Kawaii pastel, 13 Postcard, 14 Terminal (`C:\> TIME`, green
      letters), 15 Video store (a VCR: red LED digits), 16 Flip clock, 17 Analog, 18 LCD,
      19 Word clock (English, 5-minute steps), 20 LED dots, 21 Tear-off calendar, 22 Day & night arc (sun by day, moon at night).
      Each one has its own layout for 2×1, 1×1, 2×2 and 1×2 (tall: the hour over the minutes).
    - **Font** for the time and date, with any style: A the style's own (default); B–K built into Android (Bold, Regular,
      Thin, Condensed, Serif, Mono, Typewriter, Casual, Script, Small caps); L–AI come with the app (Pixel, Digital, Tall,
      Rounded, Comic book, Cartoon, Bouncy cartoon, Chunky, Bubble letters, Spooky drip, Neon tubes, Sci-fi, 3D shade,
      3D outline, Marker, Kid's handwriting, Pirate, Gothic, Fantasy, Glitch, Wet paint, Western, Stencil, Retro script).
      The list shows each font in itself. Free fonts (SIL Open Font License / Apache 2.0): files and licences in
      app/src/main/assets/fonts (about 2 MB; terminal.ttf = VT323, the Terminal style's letters). Letters a font
      doesn't have (Thai, ♡ …) come from Android's own fonts.
    - **Transparency** with a style fades its background (card, paper, cells, space, water, compass …); the time, the date
      and stickers stay. From 60 % a thin outline goes round the time and date (no blur, no shadow).
    - Each Clock keeps its own look (saved by the app, not in the layout: older versions just show it Plain).
  - **Hold a game and drag it** to put it somewhere else, like Cocoon. Your order is saved and Sort switches to "My order".
    Moving works in All games, Favorites and All apps.
  - **Hold a game and let go** (or press **Y**) to open its Options, a card on the look's own background (solid, no
    blur): the game's picture, system, play time and ★ at the top; big buttons for **Launch · Favorite · Move · Edit
    layout**; then **Pictures** (Box art, background & logo › · Move the top picture › · Top picture: Background | Box
    art, only when it changes something – see below), **Game** (Change name ›: your own name for the game, shown and
    sorted everywhere in Twin – the file isn't renamed, its pictures, play time and favorite stay; then Use the file's name
    brings the old one back · Emulator › opens the list right in the card · All PS2 games in a folder: a switch · Now playing screen ›: this game's own, see
    [Now playing](#now-playing-while-a-game-plays)) and **Hide this
    game**. Apps: **Open · Favorite · Pin to dock · the other screen**, then In the game list, Top screen background,
    App info. D-pad + **A** choose, **B** back / close, **Y** close; or touch (tap outside the card closes it).
    It takes the look's style: Departure board = typewriter letters and a yellow edge, Kawaii = rounder with a sticker
    border, Galaxy = a violet edge, Terminal = square-ish with a green edge, Video store = a yellow edge.

**Settings** (gear in the dock, or START) is organized in groups. See [Settings](#settings-gear-in-the-dock-or-start).

Games and apps always open on the **top** screen. If the bottom screen is off (single-screen mode),
the grid moves to the top screen by itself.

## System folders (e.g. all PS2 games in one tile)

- Press **Y** on any PS2 game → **Put all PS2 games in a folder**. On "All games" they now sit in one **PS2 folder**
  tile. Each folder shows a **picture of its platform** (handheld, two-screen, disc console, cartridge console,
  arcade cabinet, PC, phone …) in the system's color, with its name and the number of games. Favorites still shows the games themselves.
- **A** (or tap) opens the folder; **B**, or the **‹ PlayStation 2** chip in the filter row, closes it.
  Inside, everything works as usual: Launch, Y options, Move, box art.
- **Y on the folder**: Open · Move · **Change icon** (Platform picture · Game covers, the first 4 in a grid · **From SteamGridDB** (square pictures; search any game) · from your files) ·
  Emulator · **Take PS2 games out of the folder** (they show with all games again).
- Or switch each system on / off in **Settings → Games & folders → System folders**.
- **Top screen background** for a folder or an app: press **Y** on it → **Top screen background** →
  **From SteamGridDB…** (search any game name, tap a background) or a picture from your files (or remove it). It shows on the top screen like a game's background, and blurred behind
  the bottom grid. Games keep theirs under **Box art, background & logo**.

## Which screen an app opens on

- If the top screen shows the launcher, a game or app you open goes to the **top screen**.
- If the top screen is **already in use** (a game or another app is open there), a new **app** opens on the
  **bottom screen** instead, so it doesn't replace what's on top. Example: play a game on top, then tap YouTube in
  the dock: YouTube opens on the bottom screen and your game keeps running on top.
- Web pages opened from Twin (Settings → About, Check for updates, the SteamGridDB key page, the RetroAchievements
  pages, store search) follow
  the same rule: while a game or app is on top, they open on the bottom screen.
- Games always go to the top screen.
- Tapping the same app that's already on top just brings it back up there.
- Want the other screen? Press **Y** on the app: **Open on top screen** / **Open on bottom screen**.
- Don't like it? **Settings → Home & system → Top screen already in use → Replace** (new apps and pages replace the top one).
- Twin's short messages ("Saved", "The dock is full" …) show on Twin's own screen, never over a game or app:
  on the screen you used, or on the other one if a game or app is there. If an app covers that screen while a
  message is showing, the message moves to the other screen. If Twin is on neither screen, it shows only if
  Twin comes back within those few seconds (the folder picker's own hint still shows over the picker).

## When an app is on the bottom screen

You can keep an app on the bottom screen (a guide, a video, chat…) while you play on the top screen.
It goes there by itself when the top screen is in use (see above), or use **Y → Open on bottom screen**, or move it
there with the Thor's own screen tools.

- While an app is on the bottom screen, the grid can't be seen down there. **The top screen turns into the full
  launcher by itself**, in a minimal look: 2 rows of games (pages with dots), and the selected game's name with
  "system · emulator" underneath (a long name gets smaller or goes on two lines, always in full). No button hints. With a themed style (Departure board,
  Galaxy, Underwater, Storybook, Treasure map, Paper cut-out, Secret file, Metro map, Kawaii pastel, Postcard, Terminal,
  Video store) it matches that style: its background, its tiles, and its colors for the clock and the name (board
  letters on the Departure board, green VT323 letters on the Terminal, tall capitals in the Video store); with the other styles it's a plain dark background. It has all your games, filters (L / R), App (X), Options (Y) and Settings (START), with touch
  and controller. Your app on the bottom screen keeps running.
- When you want the grid back down: press **Home on the bottom screen** (or close the app there).
- If you close the app on the bottom screen, or press Home down there, the grid comes back to the bottom by itself
  and the top screen goes back to the big game picture.
- Pressing Home on the top screen doesn't push your app off the bottom screen any more.
  One exception: if a game put its own second screen there (like a DS or 3DS emulator), the launcher takes the bottom
  screen back when you come home, the same as before.

## Twin keyboard

Twin's own keyboard, made for the Thor's two screens. It opens on the **lower half of the bottom screen**, so the app
you type in keeps its whole screen, and it can type into an app on either screen.

- **A text box in any app** (Play Store search, a browser, a chat …): tap it and Twin keyboard opens on the bottom
  screen (Twin keyboard is your main keyboard). Enter does what the box wants (Search, Next …) and the keyboard goes.
  With an app on each screen it's the same keyboard: the keys go to the box you tapped last.
- **A game with no text box** (a Windows game that asks for your name and has no keyboard of its own): tap the
  **keyboard button in the dock** (between ••• and the gear), then **tap the game once** so it has the controller,
  and type. The keys go to the game like a USB keyboard's; the line on top shows what you typed. Tap the button again
  (or **Close**, or SELECT) to hide it, and the controller goes back to the game.
- **Keys**: ABC (letters, Shift once / twice = caps, space, Enter) · **?123** (numbers and signs) ·
  **PC** (F1–F12, Ins, Del, Home, End, PgUp, PgDn, Esc, Tab, Ctrl, Alt, Shift, arrows, Alt + Tab, Alt + Enter, Alt + F4).
  Like on Android's own keyboard, the keys at the bottom left go to the other keys: **?123** in ABC, and in ?123 **ABC**
  (the letters again) and **=\\<** (more signs: ~ | € £ ° { } [ ] < > …; **?123** there goes back).
  Tap **Ctrl** or **Alt**, then a key: Ctrl + C. The line on top says where the keys go, and "Sent: F5" for keys
  you can't see.
- **Copy · Paste · Cut** (on the top line, between the sets and **Close**): they send Ctrl + C, Ctrl + V and
  Ctrl + X, like a PC keyboard. In a text box, Copy and Cut take what's selected there (select it in the app, or
  with Shift + ← → on the PC keys); nothing is copied out of a password box. In a Windows game or program they're
  its own shortcuts. **Close** hides the keyboard (SELECT does too).
- **The Thor's buttons** while it shows: D-pad (or stick) moves the ring, **A** types, **B** deletes (hold to keep
  deleting), **X** space, **Y** Shift, **L1 / R1** ABC ↔ ?123 ↔ PC, **START** Enter, **SELECT** hides. The buttons
  that do a key's job are written on it.
- **On / off**: Settings → Home & system → Keyboard → **Twin keyboard**. Off: no button in the dock, text boxes get your
  other keyboard (the one you had before), and the steps below are hidden. On again: Android's list opens, choose Twin
  keyboard there.
- **Set it up once**: Settings → Home & system → **Keyboard**: 1. Turn on Twin keyboard (Android's keyboard list;
  it shows its usual warning for any keyboard) · 2. Let it open on the bottom screen ("Display over other apps") ·
  3. Make it your main keyboard (Android's "Choose keyboard" list; it opens on the screen you touched last, so it may
  be the top one). Each step shows ✓ when done. The dock button takes you there until all 3 are done.
- **Where it opens**: Bottom screen (default) or **With the app** (on the app's own screen, like other keyboards).
  With the bottom screen off, a text box gets it on the app's screen.
- English letters for now: no word suggestions, voice typing or emoji. **Nothing you type is kept**, and it goes
  nowhere but into the app you type in.
- To go back to your old keyboard: turn **Twin keyboard** off (above), or step 3 again (choose it).

## Now playing (while a game plays)

Start a game from Twin and, while it's on the top screen, the bottom screen goes **black, with nothing on it** (the
default). Windows games get a plainer black screen instead, see [Windows games](#windows-games-winlator--co). Like Cocoon:
- **Touch it** (or press a button that reaches Twin; a swipe counts too, only holding still opens the editor): your games come back, with a **Playing <game> · 12:34 ↩** button
  at the bottom. Tap it to go back. Leave the games alone for the **Dim after** time and Now playing comes back by itself.
- With something on it, it **dims** after that time. **How dim** sets how much darker, in steps of 10 % with − / +
  (70 % at first; 100 % = black). **Burn-in guard** (on by default):
  while dim, what's on it moves a little every minute.
- It has the **shape of your bottom screen** (the Thor's, 4:3 …) and fills it to the edges. What you put on it keeps its size
  and its place in % of the screen.
- Close the game (Twin's top screen is back) and it ends. Apps don't start it; neither does a game whose emulator
  takes the bottom screen itself.
- The **Play timer** (and the Playing button's time) leaves out the time the screen was off, like Play time.
- With **Real play time** allowed (Usage access): switch from the game to another app in Recents and, after a few
  seconds, your games show instead; go back to the game and Now playing is back. (Asleep or locked doesn't count.)
  Without it, Now playing stays until Twin's top screen is back, as before.
- **The default:** **Settings → Home & system → While you play → Change the Now playing screen ›**. Every game shows
  it (each fills it with its own pictures), unless it has its own.
- **A game's own:** **Y on the game → Now playing screen ›** (it says *Default* or *Its own*), or hold the Now
  playing screen while that game plays. It starts from the default; what you change is for that game only. **Default** (a
  fifth button there, next to Reset) puts it back on the default, and it follows the default again. Saved for next time.
  - **Background** (the top left button; with the controller: **START → Background**): **Black**, **The game's
    background**, or **My own picture…** (a picture you downloaded, chosen from your files). It is for what you are
    changing: in the **default** (Settings → While you play) your picture shows behind **every game** that has no own
    screen; in **one game's own** screen it shows for **that game only**. The title of the menu says which one it is
    (*all games* or *the game's name only*). Drag, pinch and twist it like the game's background. A picture that no
    screen uses any more is deleted by itself.
  - **+ Add**: **My picture…** (first in the list: opens your files, so you can pick an image you downloaded; the
    whole picture is put on the screen, up to 3 of them), Icon, Logo, Tall grid (all three can be on it together), Game
    name, Play timer, Clock, Date, Battery, **Achievements** (signed in to RetroAchievements only, see below), Text (up to 3). Pick a picture on the screen: **Change picture** takes
    another image from your files and keeps its place and size. A picture is saved with the screen it is on (the default,
    or one game's own) and deleted by itself once no screen uses it. Free style: drag anything anywhere (it snaps to the middle); two fingers on it: **pinch** for its
    size (from 0.3× to 3×), **twist** to turn it (it snaps straight when it's near). Pick one: **Normal** (its normal
    size, straight), **Remove**, **Edit text**; a **Clock** also has **Style** and **Font** (below). **▲ / ▼** pull it **up**
    (in front of the thing it covers) or **down** (behind the thing that covers it), one thing at a time; faint when it
    can't go further. So a Clock hidden behind the Icon: pick the Clock, tap ▲ (or pick the Icon and tap ▼). The order is
    saved with the screen. **Battery** while it charges: a bolt, and a light runs through the charge
    (while the screen is bright, and for a few seconds after you plug in; dim, it holds still, the bolt stays); plugged
    in or out, it pops for a moment.
  - **Clock look** (pick the Clock, then **Style** / **Font** / **Transparency**; with the controller: **START**): the same choices as the Clock
    widget's (see *Clock look* above). **Style**: **Plain** (as before, the default), **Match the top screen**, or one of
    20 (1 Showcase … 20 Day & night arc); **Font**: A the style's own (default), B–K built into Android, L–AI that come
    with the app. **Transparency** (slider, 0 % solid to 100 % only its text; D-pad ◀ ▶ 10 % at a time) fades a style's card,
    as on the widget; from 60 % a thin outline goes round the time and date. With a style the Clock is drawn on its own
    card, with the date; pinch, twist and move it like the rest. Each Now playing screen keeps its own Clock look (in its
    layout; a screen saved by an older version stays Plain and solid).
  - **Background**: Black, or **the game's background**. Free style too: drag it anywhere, **pinch** to zoom (0.1× to
    4× of filling the screen), **twist** to turn it; it can go partly off the screen (80 px of it always stays on).
    **− / +** zoom, **Whole / fill** (straight, in the middle), **Reset**. Where it doesn't reach: black (never
    blurred). A screen saved by an older version looks the same until you change its background.
  - **Reset**: back to black. **Done** saves. At the top it says what you're changing: *Default · all games* or
    *<game> only*.
  - Controller: D-pad chooses · **A** picks it up / drops it (D-pad then moves it, the way you press) · **L / R**
    smaller / bigger (the background: zoom) · **L2 / R2** turn 15° · **X** normal (background: whole / fill) ·
    **SELECT** + Add · **START** everything in the tool bar (Background, Add, Default, Reset, Done; with a Clock picked, its Style, Font and Transparency first; with anything picked, **Pull up** / **Pull down**) · **Y** done ·
    **B** drops it or closes.
  - **Achievements** (your [RetroAchievements](#retroachievements-your-achievements-like-cocoon)): the trophy,
    **12 / 45** (or Mastered / Completed / Beaten), a › and a bar of how far you are, in the look's letters and colors.
    It shows only while you're signed in, and only for a game that has achievements. Signed out it isn't there at all
    (and isn't in + Add), and on a game without achievements it shows nothing, even when it's on the screen. In the
    editor a game without them shows a faded example, so you can put it in place. **Tap it while you play: all your
    achievements** for the game, on the bottom screen, with their badges (unlocked first, then the locked ones in grey;
    **A** on one: what to do, the points, when you unlocked it). **B**, **Y** or a tap beside the card goes back to Now
    playing. It's the only thing on Now playing a tap does something with: a tap anywhere else shows your games, and
    holding still changes the screen, as before. Left alone for a minute (or the Dim after time, if that's longer), the
    list closes and Now playing dims. Your progress is asked for again every few minutes while you play.
- Off: **Settings → Home & system → While you play → Now playing screen**.

## Add your games (no folder rules)

Only folders you add yourself are used; nothing is searched on its own, and tapping the empty home screen doesn't
add folders. Go to **Settings (START) → Games & folders → + Add a folder** and pick **any** folder, with any name,
anywhere. Remove one with its **✕**.
Then answer **"What's in this folder?"**:

- **Mixed – detect each game** (recommended): every game is recognized by its file type.
  `.gba` is GBA, `.nds` is DS, `.sfc` is SNES, `.z64` is N64, `.3ds` is 3DS, `.nsp` is Switch, and so on.
  Shared file types like `.iso`, `.chd`, `.cue` and `.zip` are recognized when a folder on the way is named after
  the system (`psx`, `PS2 games`, `Dreamcast`…). Otherwise they're skipped.
- **Only one system**: pick e.g. *PlayStation Portable*, and every PSP file in that folder counts as PSP. No folder names are needed.


Extras:
- Titles are cleaned up: `Super Game (USA) [!]` shows as `Super Game`.
- `.cue` / `.m3u` / `.gdi` games show once. Their track and disc files are hidden.
- **Box art:** see the next section (SteamGridDB), or put your own image with the same name next to the ROM
  (`Golden Sun.png` next to `Golden Sun.gba`, or in `media/covers`). ES-DE's `downloaded_media` works too.

## Change a game's name

Wrong or ugly name? Press **Y** on the game → **Change name**, type the new name, **Save**.

- Only Twin shows the new name (tiles, top screen, A–Z order). The ROM file isn't renamed.
- Its box art, play time, favorite and place in your own order stay.
- SteamGridDB searches the new name next time (what it found under the old name is forgotten).
- Back to the old name: **Y → Use the file's name** (Android games: **Use the app's name**), or save an empty name.

## Android games (Play Store) in your game list

Games you install from the Play Store can sit with your emulator games:
- In **••• All apps**, press **Y** on the app (or hold it) and choose **Add to game list**.
- Or **Settings → Games & folders → Play Store games → Add N found** adds every app marked as a game in one tap
  (not emulators and apps for Windows games: they run your games, they aren't one).

They show under **All games** with an **Android** badge and work like any other game: the 4 art boxes (SteamGridDB or
your own files), auto-scrape, favorites, moving, and **A** to play. Without art, the tile shows the app's own icon.
To take one out: **Y → Remove from game list**. The app stays installed.

## Windows games (Winlator & co.)

Winlator keeps its games inside its own app storage, and its game screen can't be opened by other apps, so Twin gets
them the way a home screen does: as **shortcuts**.
- Twin must be your home screen (**Settings → Home & system → Make Twin your home screen**). Android only lets the
  home screen take shortcuts and open them.
- In Winlator: **hold a game → Add to home screen**. Twin takes it right away (no question) and you stay in Winlator.
  The game shows up under **All games** with a **PC** badge, in the **Windows (PC)** system, with its own icon until
  you add box art (SteamGridDB finds most PC games by name).
- **A** starts it straight in Winlator. **Y → Remove shortcut** takes it off Twin (add it again from Winlator any time).
- Shortcuts you pinned to another home screen before don't move over (Android keeps a list per home screen): add them
  again once from Winlator.
- Works the same for other apps that pin shortcuts (Mobox, GameHub, MiceWine …: Windows games; anything else goes to
  ••• Apps).
- Winlator forks that can be opened by frontends (Winlator CMod, Ludashi, MiceWine) also play `.desktop` files from a
  `windows` games folder, like NeoStation does.

**Twin steps aside while they play.** Windows games need all the memory there is, and Android never takes memory from an
app that's on a screen. So when you start one from Twin (or open Winlator, GameHub … itself), the bottom screen turns
plain black: a tiny screen in its own process (`:rest`). All the rest of Twin is then in the background like any home
screen, and if memory runs out Android stops Twin, not the game. Twin is back when you leave the game, and your play time
still counts.
- **Tap the black screen twice** for your games. (One tap only says so.) Leave them alone for the **Dim after** time and
  it's black again.
- **Settings → Home & system → While you play → Twin steps aside for**: *Windows* games (the default), *All games*, or
  *Off* (Now playing shows for Windows games too, as before).
- It works for what you start from Twin. With **Usage access** on, also for a Windows game opened another way (from
  Recents …).
- **The game stays the app in front.** Of the two screens Android counts only the one used last as in front, and when
  memory runs out it closes everything that isn't, a game on the other screen too. So while a Windows game plays, the
  controller stays with the game: Twin's bottom screen is for touch only. When something else takes that place (Home
  pressed down there …), Twin gives it back to the game right away.
- **Another app next to the game** (a guide in the browser …): each touch on it takes that place from the game. Turn on
  **Settings → Home & system → While you play → Keep Windows games safe next to other apps** (Android's "Display over
  other apps"): the game has it back right after the app opens, and 2 seconds after each last touch down there. Without
  it Twin can do that only once, when the app has opened. While you're touching the app the game isn't safe, and a
  browser takes memory from it too.
- If Android stops Twin while your games show down there, the bottom screen comes back black; tap twice for your games.
- Pressed **Home** while a Windows game was still starting? **A** on it goes on where it was.
- Choosing a game that's already running asks first, as starting it again would close it: press **A** (or tap) again
  within 5 seconds to start it over. An Android game just comes back to the front.
- Twin knows these emulators by their package name, the name you see and the files inside, so renamed builds count too.

## The picture in the top screen's frame

Most top styles show the game's background picture in a frame (Metro map, Secret file, Paper cut-out, Treasure
map, Kawaii, Postcard, Terminal, Video store's TV …). A background is very wide, so only its middle fits and the important part can be cut off.
- **Y on the game → Move the top picture.** The top screen shows it live:
  - **D-pad** (or drag on the bottom screen) moves it, **L / R** (or pinch) zooms out / in,
  - **X**: the whole picture ↔ fill the frame (empty sides get a soft blur of the same picture),
  - **SELECT**: back to the middle, **A** saves (just for this game), **B** cancels.
- **Pictures stay with their game**: replacing one deletes the old file (any format), removing one deletes it. An
  Android / Windows game whose app renames it keeps its pictures (they get the new name the first time it shows).
- **Y → Top picture: Background | Box art** shows the box art in the frame instead (and back again). It's only there
  when it changes something: the top style frames the picture (Departure board, Treasure map, Paper cut-out, Secret
  file, Metro map, Kawaii, Postcard, Terminal, Video store) and the game has both a background and a box art.
- **Settings → Look & sound → Pictures in frames**: start every game with **Whole picture** or **Fill the frame**.

## Bottom screen wallpaper

**Settings → Look & sound → Wallpaper → Bottom screen wallpaper.** One wallpaper; choosing a new one replaces the old one.
- **From SteamGridDB…**: search any game and pick one of its backgrounds. **From my pictures…**: any picture on the
  device (Downloads, SD card, Gallery …).
- It's behind the games instead of the look's own background, in every look (the tiles stay the same).
- **Turn it off / on** (it's kept), **Shade behind the games** (None / Light / Medium / Strong, so names stay easy
  to read), **Delete the wallpaper**.
- **Move the wallpaper**: the games hide, drag the picture itself (pinch to zoom), or the controller:
  **D-pad** moves, **L / R** zoom, **X** whole ↔ fill, **SELECT** back to the middle, **A / Y** save, **B** cancels.

## Box art from SteamGridDB (4 pictures per game, like Cocoon)

| Picture | Where it shows | SteamGridDB type |
|---|---|---|
| **Square tile** | Bottom-screen grid | grid 512×512 / 1024×1024 |
| **Box art** | Top screen, left | grid 600×900 (tall box) |
| **Background** | Top screen, behind everything (dimmed so text stays readable) | hero |
| **Logo** | Top screen, instead of the title text | logo (transparent) |

If a game has no square tile, the grid uses its box art (cropped). Without a background or logo, the top screen
uses the system color and the title text.

The logo shows instead of the name in these top-screen styles: **Showcase** and **Card** (next to the box art),
**Glass card** (on the picture, above the card, with a thin dark edge so it reads on bright art), **Galaxy** (the title
in space, beside the planet), **Underwater** (in a brass rim like the porthole's, its shadow in the deep),
**Treasure map** (Inked: aged, a thin ink line round it, a little tilted · Scroll: in full color on a paper scroll with
rolled ends; the lines under it move down a little), **Metro map** (Sign: on a black station sign with the line badge
and a strip in the line's color · Flat: beside the line badge, a thin outline),
**Kawaii pastel** (a sticker: a white edge and a lavender line, tilted), **Paper cut-out** (cut out of paper, stuck on
top of the info card), **Video store** (on the tape box, instead of the name). Edges are the logo's own shape, never blurred. The other styles keep the name, in their own
lettering. **Settings → Look & sound → Game logo on the top screen**: off, every style shows the name. With the
Treasure map or the Metro map in use (and logos on), the row under it picks its look: **Logo on the treasure map**
(Inked / Scroll) or **Logo on the metro map** (Sign / Flat); with any other style the row isn't there.

Twin uses only [SteamGridDB](https://www.steamgriddb.com). You need a free API key:
**Settings → Box art → Get a free API key** opens the page on the top screen. Sign in, press *Generate API Key*,
copy it, come back and tap **API key**: a copied key fills itself in, just press Save.

**Your API key is kept safe.** Twin saves it encrypted (AES-256-GCM) with a key that lives in Android's Keystore, so other
apps can't read it and it is never written as plain text. It is left out of Android backups and phone-to-phone
transfers (after a restore you just paste it again), and it is only ever sent to SteamGridDB's own API over https
(never to the picture servers, and never along a redirect). While you type it, it is hidden (**Show** reveals it) and the
dialog is kept out of screenshots; Twin clears it from the clipboard after you save. If a phone can't encrypt, Twin keeps
the key in memory only and asks again after a restart. Builds before 0.9.570 saved the key as plain text:
the first start of a newer build moves it into the vault and removes the plain copy. If you shared or backed up an
older build's data, make a new key on steamgriddb.com and paste that one.

**By hand:** press **Y** on a game (or hold it) and choose **Box art, background & logo**.
1. **Search**: the game's name is already filled in. Tap the box to type another name, then pick the right game.
   Twin remembers your choice, so next time it opens straight at step 2. Use **Change game** to search again.
2. **4 boxes**: Square tile · Box art · Logo · Background. **Tap a box** to choose where its picture comes from:
   - **From SteamGridDB**: all its pictures of that kind
   - **From my files**: any picture on the Thor or SD card (Downloads, Gallery …), using Android's file picker
   - **Remove**
   **✕** clears a box. **Auto-fill empty boxes** fills every empty box from SteamGridDB. **Clear all 4** removes them all.
   Your own pictures work for any game, even with no SteamGridDB match or no API key. Auto-scrape never replaces them.
3. **Choose**: tap the picture you like. It's saved right away.

**Automatically:** **Options → Box art**
- **Scrape missing pictures**: fills the missing pictures for all games, with progress and a stop button.
- **Auto-scrape new games**: runs after each scan.
- Scraping (auto or **Scrape missing pictures**) pauses while a game or app is on the top screen and goes on when Twin's
  top screen is back (Settings shows *Paused while the top screen is in use*). It runs at low priority, so a game gets the CPU first.
- **Scrape square tile / box art / background / logo**: choose which of the 4 auto-scrape downloads (all on by default).
- **Not found last time → Try again** · **Delete all scraped pictures**

**Where pictures are saved:** Settings → Box art → **Save pictures in**. Choose any folder, including on the SD card,
with Android's folder picker (you can create a new folder there too). Twin moves your saved pictures to the new folder,
and you can switch back to **Inside the app** anytime. Files have readable names, like `Golden Sun [1a2b3c4d] box.webp`.
A hidden `.nomedia` file keeps them out of your Gallery; it goes again when your pictures move away. Twin only ever moves
or deletes its own files, never anything else in that folder.

**Compress pictures** (Settings → Box art, on by default): every picture you save – from SteamGridDB or one of your
own files – is stored as a .webp at the size it's shown at, in high quality: it looks the same, the file is much smaller
(a picture that's already smaller than that is kept as it is). **Off**: pictures are kept exactly as downloaded, in their
original format and size (`… box.png`, `… bg.jpg`). The switch is for new pictures; the ones already saved stay as they are.
Folder icons and folder / app backgrounds follow it too.

**Loading pictures**: the tiles nearest the selected game load first, then the ones just off the screen; tiles you've
scrolled far past are skipped. Each grid tile keeps a small copy of its picture in Twin's cache folder (made the first
time), so it loads several times faster after that; a changed picture gets a new copy, and Android may empty that
folder any time (the copies are made again). While you rest on a game, the next and previous games' top-screen
pictures load in the background, so the top screen shows them at once.

**Pictures in memory**: up to 100 MB on the Thor (75 MB with 6 GB of RAM, 50 MB on smaller devices), so going back and
forth shows them at once. When you start a game, 3/4 of them go back right away.

**While a game or app is on the top screen** Twin makes itself as small as it can, however it was started (from Twin,
from Recents, inside GameHub …). A second after it covers Twin's screen, every picture that isn't on a screen goes (like
NeoStation): app icons, folder pictures, achievement badges, backgrounds and the wallpaper too. What the bottom screen
shows stays (the games on it and the dock's icons, or what Now playing shows), so nothing blinks. Your game folders
aren't watched and Wi-Fi, Bluetooth … aren't listened to until you're back. Use the bottom screen meanwhile and what you
look at loads as always; left alone for 30 seconds it gets small again. Back in Twin, the pictures load again (a moment
for the first ones) and new games in your folders are found a few seconds later. Android short of memory: all pictures
nobody sees (they load again quickly from the small copies).

Images that are NSFW or meant as jokes are filtered out. The pictures are made by the SteamGridDB community.

## RetroAchievements (your achievements, like Cocoon)

Sign in once in **Settings → Achievements** with your [RetroAchievements](https://retroachievements.org) **username**
and **Web API key**, like in Cocoon. This is not your password. **Get your Web API key** opens retroachievements.org on
the top screen. Sign in there, open **Settings → Authentication** and copy your Web API key. Then come back and tap
**Sign in**: a key you just copied fills itself in. Twin checks the name and key with RetroAchievements before it keeps
them, and the box tells you what was wrong if they don't work.

- **Signed out, nothing shows** anywhere but Settings, and Twin asks RetroAchievements nothing.
- **Only games that have achievements show them.** Twin finds each game the way your emulator does, by the
  RetroAchievements hash of the ROM file. That covers:
  - cartridges, also inside a .zip, including the NES / FDS, SNES, PC Engine, Atari 7800 and Lynx headers and every N64 byte order
  - Nintendo DS
  - PlayStation, PS2 and PSP discs (.iso, .bin / .cue)
  - Sega CD and Saturn discs
  - arcade games, by file name

  Other files (.chd, .7z, .cso, 3DS, GameCube / Wii, Dreamcast, PC Engine CD, DOS …) are found by their name. A game
  Twin can't find shows nothing.
- **Top screen**: the trophy and your progress (**12/45**) next to the clock for the selected game, in the letters
  and colors of the style you use. The trophy is filled in once you have them all. Turn it off in Settings →
  Achievements → Progress on the top screen.
- **Y on a game → RETROACHIEVEMENTS**:
  - **Achievements** (12 / 45 · 26 %) opens all of them with their badges: unlocked first, then the locked ones with grey
    badges. **A** on one shows all of it: what to do, the points, and when you unlocked it (in hardcore or not).
  - **RetroAchievements game** shows which game Twin found (by hash, by name, or your pick). You can pick another one
    with a similar name, go back to **Find it automatically**, or choose **Not on RetroAchievements** to show nothing
    for that game. Undo that in Settings → Achievements → Games you picked yourself.
- **Now playing**: put the **Achievements** widget on the bottom screen while you play (Settings → Achievements → On
  the Now playing screen, or + Add in the Now playing editor). Tap it for all of them. See
  [Now playing](#now-playing-while-a-game-plays).
- You unlock achievements in your emulator (RetroArch …), so sign in to RetroAchievements there too. Twin shows your
  progress and asks for it again after you play.
- **Your key is kept like the SteamGridDB key.** It is encrypted with a key in Android's Keystore and never goes into
  backups or phone-to-phone transfers. It is only ever sent to RetroAchievements' own API over https, never along a
  redirect. While you type it, it is hidden and kept out of screenshots, and Twin clears it from the clipboard once
  you're signed in. **Sign out** removes the key and your progress from the phone.
- Twin downloads the list of games with achievements once a week, for each system you look at. It asks for your
  progress on a game when you look at it, and keeps it 15 minutes. **Settings → Achievements → Check again** asks
  again right away.

## Supported systems & emulators

The first installed emulator in each list is used. Change it for **all games of a system** in **Settings → Emulators**
(or **Y → Emulator** on the system's folder). **Y → Emulator** on a game changes it for **that game only** (the row
says "· this game"); **Same as other … games** there takes it back, and **Change it for all … games** sets it for
every game of that system.

- Besides the ones in the table, Twin knows **about 600 more emulator versions** (Turnip / Play Store / nightly
  builds and forks, e.g. NetherSX2 Turnip, ARMSX2 Play Store, Eden variants, Citron, Sudachi, Lemon, Kenji-NX …).
  Their package names and launch details come from NeoStation's public emulator list (GPL-3.0); only those
  facts are used (`EmuDb.kt`, made by `tools_gen/gen_emudb.py`).
- Still not found? **Y → Emulator → Other app…** lists every installed app (emulators first). Pick yours and Twin
  hands it the game the standard Android way; if that app can't take a file, Twin just opens it. On a game it's for
  that game only; in Settings → Emulators for the whole system.
- 3DS: apps made from Azahar's code (**Azahar RF** and other forks) show up in the 3DS list by themselves, with
  their own name.

### How games are handed to emulators
Most emulators on Android 11+ can't read your SD card by path, so Twin hands each one the game the way NeoStation
and ES-DE do:
- **Twin's own link** (`content://com.twin.launcher.roms/…`) with read access, for ARMSX2, Dolphin, Azahar, PPSSPP,
  Mupen64Plus, melonDS, Redream, Eden … (NeoStation does the same with its file sharer). The sharer runs in its own
  small process (`:roms`): Android closes every app still reading a shared file when the app that shares it stops, so
  if Android stops Twin to free memory (or Twin crashes) while you play, the game keeps running.
- If Android stops Twin while a game or app is on a screen, Twin comes back knowing it: it doesn't put its grid over
  the app on the bottom screen, and new apps still open on the free screen.
- **A shared folder's link** for emulators that only take Android's folder links (Flycast, DraStic, NetherSX2,
  ePSXe, Yaba Sanshiro, Pizza Boy …) and for .cue / .gdi games, whose other files must be found next to them.
  The first time one needs it, Twin opens Android's folder picker at your games folder: tap **Use this folder →
  Allow** once (pick your `roms` folder and it covers every system). See / add them in **Settings → Emulators →
  Folder access**. Folders you add with **+ Add a folder** are shared automatically.
- **The real path** for emulators that read files themselves (RetroArch, DuckStation, Kenji-NX …).

Since Android 13 an emulator only receives a link that matches what its manifest accepts. If Android says no,
Twin offers the same game the next way (with a file type, without one, then as `file://`) before trying the next
installed emulator. A `.m3u` disc list opens as its first disc in emulators that can't read lists (ARMSX2,
NetherSX2, Dolphin).

| System | Emulators detected |
|---|---|
| NES, SNES | RetroArch (FCEUmm, Nestopia / Snes9x), NES.emu, Snes9x EX+ |
| Game Boy / Color | Pizza Boy C (Pro), RetroArch (Gambatte, mGBA), GBC.emu |
| Game Boy Advance | Pizza Boy GBA (Pro), RetroArch (mGBA, gpSP), GBA DS, GBA.emu, SkyEmu |
| Nintendo DS | DraStic, melonDS, RetroArch (melonDS, DeSmuME), NooDS |
| Nintendo 3DS | Azahar, Azahar Plus, Azahar RF and other Azahar forks, Lime3DS, Mandarine, Borked3DS, Citra – also Azahar's compressed `.zcci` / `.zcxi` / `.z3dsx` games. Install files (`.cia`, `.zcia`, `.bcia`) are hidden: install them in Azahar, it starts them from its own list |
| Nintendo 64 | Mupen64Plus FZ (Pro), RetroArch (Mupen64Plus-Next, ParaLLEl) |
| GameCube / Wii | Dolphin, Dolphin MMJR / MMJR2 / Handheld, RetroArch Dolphin |
| Switch | Eden, Citron, Sudachi, Kenji-NX |
| PS1 | DuckStation, RetroArch (SwanStation, PCSX ReARMed), ePSXe, FPse64 |
| PS2 | NetherSX2, ARMSX2, RetroArch Play! |
| PSP | PPSSPP (Gold), RetroArch PPSSPP |
| Mega Drive, Master System, Game Gear, 32X, Sega CD | RetroArch (Genesis Plus GX, PicoDrive, Gearsystem), MD.emu, Pizza Boy SC |
| Saturn | Yaba Sanshiro 2 (Pro), RetroArch (YabaSanshiro, Beetle Saturn), Saturn.emu |
| Dreamcast | Redream, Flycast, RetroArch Flycast |
| Arcade, Neo Geo | RetroArch (FBNeo, MAME 2003-Plus, Geolith), MAME4droid |
| PC Engine (+CD), Atari 2600/7800/Lynx, Neo Geo Pocket, WonderSwan, Virtual Boy, DOS | RetroArch |
| Windows (PC) | Shortcuts from Winlator & co. (Add to home screen); `.desktop` files with Winlator CMod / Ludashi, MiceWine |

For RetroArch, install the core you need first (RetroArch → Load Core → Download a Core).
Add or change emulators in `Systems.kt`. Each one is a single line.

## Permissions (asked on first start)
- **All files access**: to read your ROM folders. Nothing is changed or uploaded.
- **Folder access** (only when an emulator needs it): your games folder, shared through Android's picker so that
  emulator can open the game. Remove it in **Settings → Emulators → Folder access**.
- **See installed apps**: to know which emulators you have.
- **Internet**: only for SteamGridDB box art, when you search or scrape, and for RetroAchievements once you sign in.
- **Display over other apps** (only if you turn it on, for Twin keyboard or to keep Windows games safe next to other
  apps): so the keyboard can show on the bottom screen over an app there, and so Twin notices when you've finished
  touching that app and can put the game back in front.
- **Usage access** (only if you turn it on): real play time, and Windows games you didn't start from Twin.

## Controls (work on both screens)

| Button | Does |
|---|---|
| D-pad / stick | Move in the games (they never jump into the dock or the filter row by accident). Hold to fly through them (the top screen then skips its slide-in, so it stays smooth) |
| Left stick | Like the D-pad: one step when pushed, then repeating – **push it further to go faster** |
| Right stick | Like the D-pad, **fast**: for long lists, Settings and the grid (pads whose L2 / R2 are separate axes; pads whose L2 / R2 are only buttons once the stick has rested a moment; not pads that send L2 / R2 on the right stick's axes) |
| A | Play / open |
| **Y** | **Options** for the selected game/app (like Cocoon): Launch · Favorite · Move · Edit layout · **Achievements** (signed in to RetroAchievements, games that have them) · Box art, background & logo · Move the top picture · Change name · Emulator · Hide (apps: Open, Favorite, Pin to dock, the other screen, App info). In the card: **B** back / close, **Y** close |
| SELECT | Quick favorite on/off (games and apps, not folders) |
| L1 / R1 | Filters: All games ↔ Favorites (when it shows) · in Settings, the Y card, the picture picker and long menus: **a page up / down** |
| **L2 / R2** | Up to the **dock** (on the icon you were on last). In the dock: **L2** = the app on the left, **R2** = the app on the right (round the ends). **▼** or **B** back to the games |
| X | **Apps** (all your Android apps) ↔ back to games. After you open an app, or press Home, the launcher goes back to your games by itself |
| B | Back (closes menus, a system folder, or ••• Apps · in Settings: back a page, the ring stays on the spot you came from; on the first page it closes Settings) |
| START | Settings (open / close) · in Settings, **Y** also goes back one page (it never closes Settings) |
| D-pad in Settings | ▲ ▼ go row by row · ◀ ▶ go to the choices, colors, − / + or ✕ on that row · **A** flips a switch or picks a choice · coming back to a page, the ring never starts on ‹ |
| After choosing **Move** | D-pad carries the tile, **A** drops it. With a widget or a bigger tile in the grid it goes exactly one cell per press, past them too; a tap moves it to that spot |
| After a touch in Settings, the options card or a picture list | The first press only shows the ring again; the next one presses the button |
| In the dock | ◀ ▶, L2 / R2 (or stick) choose · **A** open · **Y** options (Open on top / bottom screen, **Move**, Remove from dock, App info) · ▼ or **B** back to the games. The keyboard button opens Twin keyboard |
| Twin keyboard showing | D-pad / stick move the ring · **A** type · **B** delete · **X** space · **Y** Shift · **L1 / R1** ABC ↔ ?123 ↔ PC · **START** Enter · **SELECT** hide (see [Twin keyboard](#twin-keyboard)) |
| Dock app → **Move** | ◀ ▶ carries the app to a new spot · **A** drops it (touch: tap the spot) |

Touch: tap = select, tap again = play. On the top screen, tap the **Ⓐ Launch** button itself. Hold + drag = move. Hold + let go = Options. Same in the dock.
Sort (A–Z / System / My order) is in the filter row by touch, or Settings → Games & folders.

## Settings (gear in the dock, or START)

Settings opens on 7 group tiles (a colored icon, the name, two lines on what's set, ›) on the look's own background,
solid; the last one, About, takes the whole width. Tap one to open it. Inside a group, the round **‹** / **B** / **Y** returns to the groups. On the group page,
**‹** / **B** / START closes Settings. Inside a group the settings sit in cards, one per section, each row with its
icon: on / off settings are **switches**, two to four options are **choices side by side** (Theme Own · Light · Dark ·
OLED, Game grid size, Pictures in frames Whole · Fill, Sort A–Z · System · My order, Top screen in use Bottom ·
Replace, Dim after 5 s · 10 s · 30 s · 1 min), Color is **6 dots**, Tile corners has **− / +** with a bar (tap the row for a
slider), and **›** opens a page or a list. In the Departure board look it all takes typewriter letters and a yellow edge.
Android's folder and picture pickers open on the top screen; the bottom screen stays in Settings. With a game or an app
up there they open on the bottom one.

| Group | Inside |
|---|---|
| **Games & folders** | File access · Rescan · Sort · Hidden games · Play Store games · your game folders (tap to change what's inside, ✕ to remove) · + Add a folder |
| **Emulators** | Each system you have games for. Tap one to pick from the installed emulators, or find more in the Play Store |
| **Box art** | SteamGridDB API key · Get a free API key (opens the page) · Scrape missing pictures · Auto-scrape · which of the 4 pictures to scrape · **Pictures of games that are gone** (finds the pictures of games you deleted, moved or renamed and asks before deleting them; only when every games folder can be read) · Delete scraped pictures |
| **Look & sound** | **Top screen** – every style as a card, two per row (Showcase / Glass card / Departure board / Galaxy / Underwater / Storybook / Treasure map / Paper cut-out / Secret file / Metro map / Kawaii pastel / Postcard / Terminal / Video store / Card): a picture of its top screen with your selected game, and in the corner the bottom screen that goes with it, with your games (both drawn by the launcher itself, so they look like the real thing), its name and a short note; "✓ In use" marks yours. Move onto one with the D-pad and the top screen shows it for real (the hints say **A Use …**); **A** (or a tap) uses it, **B** goes back to the one you had · **Bottom screen** – cards too, three per row: each look as a picture of the bottom screen with your games, the top screen in use in its corner, "✓ In use" on yours; **A** (or a tap) uses it. **Match top screen** (default: each top style brings its own bottom look – Showcase and Glass card → blurred game art, Departure board → board tiles, Galaxy → planets in space, Underwater → water with a porthole on the selected game, Storybook → plates on a cream page with index-tab filters and a ribbon on the selected game, Treasure map → parchment with the games in sepia, the selected one in color with a red X, ribbon-banner filters, Paper cut-out → paper-mounted cards on a paper sky, the selected one lifted on a coral mount, Secret file → photos on a manila folder with folder-tab filters, the selected one paper-clipped in red, Metro map → colored lines running through each row of games and a yellow line down the selected game's column, Kawaii pastel → tilted stickers on pink polka dots with a heart on the selected one, Postcard → stamps inside an airmail border with a red PLAY postmark on the selected one, Terminal → a list of files a page at a time, the selected one in reverse, square filter boxes, Video store → tapes side by side on one shelf, the selected one pulled up with a yellow edge, red and yellow store signs, Card → stripes) or always one of Blurred game art / Plain / Stripes / System color / Departure board / Galaxy / Underwater / Storybook / Treasure map / Paper cut-out / Secret file / Metro map / Kawaii pastel / Postcard / Terminal / Terminal windows (little green windows with short DOS names) / Video store / Video store boxes (tape boxes on wooden shelves) – the same style also sits around the Card on the top screen, and every style follows the dark / light theme and the selected game, so both screens match. **Departure board** on the bottom: black, every tile shows its whole picture with nothing drawn over it (a game without box art shows its card with the system and its full name), a yellow frame marks the selected game, the filters are words of letter cells, and the dock icons fill their square cells – no lines anywhere) · **Theme**: Style's own (default: each style as it was designed) · Light · Dark · OLED (black) – every style has all three, made to match it: Galaxy Light is a pale dawn sky, Underwater Light a bright lagoon, Storybook Dark has dark pages with cream text, Treasure map Dark is a night map in gold ink, Paper cut-out Dark a night with a moon, Kawaii Dark deep plum, the Departure board Light has white flap cells, Terminal Light is dark green on pale green paper, Video store Light a pale store (lavender on top, light wood below); OLED makes the backgrounds pure black (least power on the Thor's OLED screens) and keeps each style's colors for the details; Settings, the dock and the plain looks follow it too · Color · **Tile corners** in % (0 % square … 32 % usual … 100 % circle; − / + buttons, or tap for a slider; game tiles, folders and box art) · **Game grid** (Scroll / Pages / Free style (Scroll) / Free style (Pages)) · **File name on the top screen** (on / off) · **Game logo on the top screen** (on: the logo instead of the name, in the styles that show one · off: always the name) · with the Treasure map in use: **Logo on the treasure map** (Inked / Scroll) · with the Metro map in use: **Logo on the metro map** (Sign / Flat) · Sounds |
| **Home & system** | Two screens (top screen already in use: new apps and pages open on the bottom, or replace the top one) · **Keyboard**: Twin keyboard on / off · its 3 steps (Turn on · Let it open on the bottom screen · Make it your main keyboard, ✓ when done) · Where it opens (Bottom screen · With the app) · **While you play**: Now playing screen (on / off) · Dim after 5 s / 10 s / 30 s / 1 min · How dim (10 … 100 %) · Burn-in guard · Change the Now playing screen › (the default; see [Now playing](#now-playing-while-a-game-plays)) · Twin steps aside for (Windows / All games / Off) · Keep Windows games safe next to other apps (see [Windows games](#windows-games-winlator--co)) · **Choose which apps show** in ••• (every app with its icon: Shown ✓ / Hidden, Show all, Hide all) · Make Twin your home screen · Android settings · Twin app info & permissions |
| **Achievements** | [RetroAchievements](#retroachievements-your-achievements-like-cocoon): **Sign in** (username & Web API key) · Get your Web API key (opens the page) · signed in: your name, picture and points · Sign out · Progress on the top screen (on / off) · On the Now playing screen (opens its editor: + Add → Achievements) · Check again · Games you picked yourself (Reset) |
| **About** | Version · **Check for updates** (see [below](#check-for-updates)) · counts, credits |

## Build the APK

### Easiest: build.bat (Windows 10/11)
1. Unzip this folder anywhere.
2. Double-click **build.bat**.
3. It builds with **Java 25 (LTS)**. If you already have Java 25 (from JAVA_HOME, PATH, Adoptium, Oracle, Microsoft, Zulu or Corretto), it uses that.
   It also uses your Android SDK if it has Android 16 (API 36) and build-tools 36.0.0.
   Anything missing is downloaded **once** into `%LOCALAPPDATA%\TwinLauncher-build`.
   Every copy and new version of the project reuses it, so nothing is downloaded again.
4. You get **TwinLauncher.apk** in the same folder. If your Thor is plugged in with USB debugging on, it offers to install it.

To free the space later, delete the folder `%LOCALAPPDATA%\TwinLauncher-build`.

### Or: GitHub Actions
Upload this folder to a GitHub repository. The **Actions** tab builds it, and you download **TwinLauncher-apk** from the finished run.

### Or: Android Studio
Open the folder, then **Build → Build APK(s)**. You need a recent Android Studio that supports Android Gradle plugin 9.5,
with Gradle JDK set to 25.

### Your own signing key (for releases)
Without a key, the APK is signed with a debug key. That's fine for testing, but every PC has a different debug key,
so people can't update from one build to another without uninstalling (and losing their settings).
For public releases, make one key and always use it:

1. Make the key once (Java's `keytool`, or Android Studio → **Build → Generate Signed APK → Create new**):
   `keytool -genkeypair -v -keystore twin-release.jks -keyalg RSA -keysize 4096 -validity 10000 -alias twin`
2. Put `twin-release.jks` in the project folder and add a file **keystore.properties** next to it:
   ```
   storeFile=twin-release.jks
   storePassword=your password
   keyAlias=twin
   keyPassword=your password
   ```
   build.bat and Android Studio then sign with your key. Both files are in `.gitignore`, so they are never uploaded.
3. For GitHub Actions, add these repository secrets (Settings → Secrets and variables → Actions):
   `TWIN_KEYSTORE_BASE64` (the .jks file as base64), `TWIN_KEYSTORE_PASSWORD`, `TWIN_KEY_ALIAS`, `TWIN_KEY_PASSWORD`.

**Back up the key and passwords somewhere safe.** If you lose them, you can never ship an update that installs over
the old version.

**Build tools used:** Java 25 · Gradle 9.6.0 · Android Gradle plugin 9.5.1 (with built-in Kotlin) · Kotlin 2.4.20 ·
compileSdk/targetSdk 36 · minSdk 30. The app itself is still Java 17 bytecode, which is what Android runs.

## Install on the Thor
1. Install the APK, then open **Twin Launcher** once and tap **Allow access**.
2. To make it your home screen: **Settings → Apps → Default apps → Home app → Twin Launcher**.
3. To go back, pick AYN's launcher in the same place.
4. The **Home button** brings back Twin on the screen you last touched (if AYN's own bottom screen pops up, Twin puts
   itself back over it right away): press it while using the bottom screen and
   the game grid comes back down there (not AYN's "Search apps" screen). This works once Twin is your Home app (step 2).
   If AYN's screen still shows the first time after updating, restart the Thor once.

## Check for updates
**Settings → About → Check for updates.** Twin asks GitHub for its newest release **only when you tap it** – never on
its own, never in the background. Nothing is sent but that one question (no account, nothing about you or your games).
The row then shows:
- **Up to date** – you have the newest version.
- **1.2.0 is out ›** – tap it again to open that release on GitHub, download the APK there and install it over Twin.
  Twin installs nothing itself. The About tile on the Settings page says it too, until Twin restarts.
  While a game is on the top screen the page opens on the bottom one. Install when no game is running: Android
  closes Twin while it updates it, and a game Twin started can close with it.
- **No release yet** / **Couldn't check** (no internet, or GitHub busy) – tap to try again.

For whoever publishes Twin: give each release a tag with its version, like `v1.1.8` (Twin reads the number in the tag).
GitHub's "latest" skips drafts and pre-releases. Sign every APK with the same key, or Android won't install it over the old one.

## Files
| File | What it is |
|---|---|
| `Systems.kt` | Systems, folder names, file types, emulator list and launch details |
| `Library.kt` | Finding ROM folders and scanning games |
| `Launch.kt` | Starting games with the right emulator; starting apps |
| `RomProvider.kt` | Shares one ROM with the emulator (tiny replacement for AndroidX FileProvider) |
| `Art.kt` | Optional box art from your own folders |
| `LauncherState.kt` | Tabs, favorites, what you played last, settings (shared by both screens) |
| `MainActivity.kt`, `PreviewView.kt`, `TopBars.kt` | Top screen (big preview) |
| `Board.kt` | Departure board look: flap cells (both screens) and the top screen board |
| `Skins.kt` | Shared parts of the themed styles: the bottom-screen skin (background, tiles, filter chips, dock spots) and the top-screen painter base |
| `Galaxy.kt`, `Underwater.kt`, `Storybook.kt`, `TreasureMap.kt`, `PaperCut.kt`, `SecretFile.kt`, `MetroMap.kt`, `Kawaii.kt`, `Postcard.kt`, `Terminal.kt`, `VideoStore.kt` | The themed styles (top screen + matching bottom screen) |
| `BottomActivity.kt`, `TileGridView.kt`, `BottomViews.kt` | Bottom screen grid, filter bar, Options |
| `Controls.kt` | Controller buttons (same on both screens) |
| `DockView.kt` | The dock with pinned apps |
| `MenuView.kt` | List menus (emulator chooser, folder icon, background …); sends Y / hold a tile to the options card |
| `ItemSheet.kt` | The options card (Y / hold a tile) and the look it shares with Settings (cards, switches, choices, key hints) |
| `Icons.kt` | The small line icons of the options card, Settings and Now playing (drawn in code) |
| `AppIcons.kt` | App icons, made when first shown (two at a time; kept as small files, so the next start only reads them back) and kept only for the ones shown lately; a failed one is tried again later; Settings' app list has small ones of its own |
| `Logos.kt` | The game's logo in the top-screen styles that show it: fitted, with edges in its own shape (no blur) |
| `NowPlaying.kt` | Now playing: the bottom screen while a game plays (black, or your layout), its "Playing" button and its editor |
| `Rest.kt`, `PcApps.kt` | Windows games: the black bottom screen while they play (its own process), and which apps run them |
| `GameMode.kt` | Twin small while a game or app is on the top screen: which pictures go, and when |
| `Dialogs.kt` | Twin's small windows (questions, text boxes, sliders): on the right screen, controller included |
| `Glide.kt` | How lists, long menus and the Scroll grid go on after a flick and slide to the controller's ring |
| `Sgdb.kt` | SteamGridDB: search, covers, automatic scraping |
| `Ra.kt` | RetroAchievements: signing in, which game a file is, your progress, badges |
| `RaHash.kt` | A ROM's RetroAchievements hash (the same one your emulator uses) |
| `RaPages.kt` | RetroAchievements in the options card (your achievements, which game it is) and the sign-in box |
| `Updates.kt` | Settings → About → Check for updates (asks GitHub only when you tap it) |
| `TwinKeyboard.kt`, `KeyboardPanel.kt`, `KeyboardView.kt`, `KeyboardKeys.kt` | Twin keyboard: the Android keyboard (sends the keys), its window on the bottom screen, how it's drawn, and its keys (ABC, ?123, PC) |
| `ArtPickerView.kt` | Art screen: search → 4 boxes → choose a picture |
| `Art.kt` | Loads/saves the 4 pictures; uses your own images too |
| `StylePreviews.kt` | The pictures of each style in Settings → Top screen / Bottom screen |
| `Wallpapers.kt` | Your bottom screen wallpaper (kept, loaded, drawn behind the games); `Framing.kt` moves / zooms it |
| `Speed.kt` | Keeps slow-to-draw parts as ready pictures; redraws only what moves (bubbles, cursor); fits long names in full |

Credits: the folder layout and many emulator launch details follow what the community frontends
(ES-DE, NeoStation, Daijisho) document. This app's code is its own and shares no code with them.

## License & credits
Twin Launcher, Copyright (C) 2026 K1M5AN. Source code: [github.com/K1M5AN/Twin-Launcher](https://github.com/K1M5AN/Twin-Launcher).

Twin Launcher is free software under the **GNU General Public License v3.0 or later** (see [LICENSE](LICENSE)).
You can use, change and share it. If you share a changed version, it must stay GPL-3.0 and include its source code.
It comes with **no warranty**. **Settings → About** shows the licence, the source code link, the credits and a thank-you letter.

- **Emulator list:** `EmuDb.kt` is generated (by `tools_gen/gen_emudb.py`) from the emulator data of
  [NeoStation](https://github.com/misobadev/neostation-frontend) (`assets/systems`), Copyright (C) 2025-2026 Miguel Soto,
  GPL-3.0-or-later. Only the package names and launch details are used; they were turned into Twin's own entries on
  28 November 2026. Thanks to the NeoStation team.
- **Box art:** pictures come from [SteamGridDB](https://www.steamgriddb.com) and its community, using your own free API key.
  Twin includes no pictures from it.
- **Achievements:** from [RetroAchievements](https://retroachievements.org), with your own username and Web API key.
  `RaHash.kt` is Twin's own code. It follows the hash rules of RetroAchievements'
  [rcheevos](https://github.com/RetroAchievements/rcheevos) (MIT License), so games are found the same way as in your
  emulator.
- **Clock fonts:** 24 free fonts from [Google Fonts](https://github.com/google/fonts) (SIL Open Font License 1.1 or
  Apache License 2.0). Each one's licence is in `app/src/main/assets/fonts/licenses`, and `assets/fonts/README.txt` lists them.
- Twin Launcher is a fan project. It isn't made by or affiliated with AYN, RetroAchievements or any emulator developer.
  All game, system and emulator names belong to their owners.

