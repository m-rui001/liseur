# 38. Tinted reading papers: lemon green, pine green, light blue

Status: accepted

## Context

The reading page had four papers: Light, Sepia, Dark and Black. Two of
them are lighting conditions and two are tastes, and the tastes were both
variations on the same idea — a warm one. A reader who finds white
glaring and beige dull had nothing left to choose.

The papers people ask for by name are the ones every reading app on a
Chinese phone ships and none of the Western ones do: a pale lemon green,
a soft pine green, a light blue. They are asked for as *eye care*, which
is a claim this app cannot make and does not: what it can say is that the
page is no longer the brightest thing on the screen, and that the ink
still reads. That is a real difference on a phone in a dark room, and it
is the reader's to make.

Adding three papers looks like three lines in an enum. It is not, because
of what the enum feeds:

- **`ReaderTheme.isDarkPage`** chooses a whole accent palette in
  `readingColorScheme` (ADR 31). A paper added without saying which side
  of that line it is on compiles into a wrong answer rather than an error.
- **`readingColorScheme` derives every chrome surface from the page**, by
  mixing the page's ink into the page's paper. Those mixes are opaque and
  are tuned by `ReadingColorSchemeTest`, which measures WCAG contrast for
  *every* theme in the enum over both palettes and both e-ink settings.
  A new paper is therefore measured the moment it is added — including the
  app's own leather accent and its error red laid straight on the page,
  which a tinted paper can easily swallow.
- **`ReaderThemeChoice.resolve`** is what "follow the app" means. It must
  keep answering Light or Dark, because a tinted paper is a taste and the
  app's theme is not a request for one.
- **Readium has no theme of its own for any of them.** It ships Light,
  Sepia and Dark, and the page colour reaches the web view through
  `backgroundColor` and `textColor`, which is how Black already rides on
  `Theme.DARK`.
- **The swatch row** iterates `ReaderThemeChoice.entries` and labels each
  swatch through a string resource. A paper without a string in all six
  locales fails lint, which is the point.

## Decision

Three light papers are added to `ReaderTheme` and to `ReaderThemeChoice`,
between Sepia and Dark, so the row still reads light-then-night:

| Paper | Background | Ink |
|---|---|---|
| Lemon green | `#E8F2C6` | `#25330F` |
| Pine green | `#CFE5D6` | `#163024` |
| Light blue | `#D8EAF6` | `#15293A` |

- **All three are light pages.** `isDarkPage` is false for them, so they
  take the light palette's accents and their chrome is painted in the
  light scheme, exactly as Sepia's is.
- **Each ink is its own paper's hue pushed down the lightness range**,
  not a shared grey: a green page with a neutral black ink reads as
  dirty, and a green ink on a green page is the pairing that makes the
  paper feel like one surface rather than a tint over text.
- **They are never what "follow the app" resolves to.** `resolve` keeps
  its two answers; the tint is something a reader chooses.
- **They reach Readium as `Theme.LIGHT`** with our own background and text
  colours, the way Black reaches it as `Theme.DARK`.
- **Their names live only in `strings.xml`**, in English, French,
  Spanish, Russian, Italian and German, like every other reading-theme
  label.

## Why these values

They were not picked by eye. The constraint that decides them is not the
page against its own ink — any dark ink clears that — but the app's
accents laid straight on the page, which ADR 31 keeps from the palette
rather than deriving:

- `primary` is `Leather` (`#7A4A2B`) on a light page. For it to clear
  WCAG 4.5:1 the paper's relative luminance has to be at least **0.59**,
  which rules out every mid-tone green and blue people picture when they
  say "pine green". The papers here sit at 0.86, 0.74 and 0.80.
- `error` is Material's `#BA1A1A`, and the loading indicator's wallpaper
  accent has to clear 3:1 against the page, since it is the one accent
  allowed to stay the app's own.
- The derived chrome has to hold as well: the outline is a 65% mix of ink
  into paper and must clear 3:1 against the highest raised container,
  which is a 13% mix — the tightest pair in the whole scheme, and the one
  that sets how dark the ink has to go.

`ReadingColorSchemeTest` measures all of it, for every theme in the enum,
so a fourth tint added later is checked rather than argued about. That is
the actual reason the values are written down here at all: the enum is
now the list of papers the suite has to pass.

## Consequences

- The reading-theme row has eight swatches instead of five. It already
  scrolls horizontally, so nothing has to change; on a narrow phone the
  night papers now sit off the right edge of the row, which is where a
  reader who wants a night page will look for them.
- A stored `theme` id is unchanged for the four papers that existed, and
  the three new ids (`lemon`, `pine`, `sky`) are new strings that no
  earlier install can hold.
- Nothing about the app theme, the library, or the e-ink palettes changes.
  On a monochrome e-ink panel a tinted paper is flattened to its
  luminance like everything else, which is why the ink is chosen dark
  enough to survive that.
