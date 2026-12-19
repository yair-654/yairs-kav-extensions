<p align="right"><a href="README.md"><picture><source media="(prefers-color-scheme: dark)" srcset=".github/buttons/lang-he-dark.png"><img alt="עברית" src=".github/buttons/lang-he-light.png" height="36"></picture></a></p>

# Yair's Kav Extensions
 
Extensions and themes for [Kav](https://kavapp.link), the transit app for Israel.
Written and published independently.
 
[![Add to Kav](https://kavapp.link/img/add-to-kav.svg)](https://kavapp.link/add-source?github=yair-654/yairs-kav-extensions)
 
## Add to Kav
 
Tap the button above, or add the source by hand in Kav:
**Settings → Extensions → Sources → +** and enter `https://github.com/yair-654/yairs-kav-extensions`.
 
Extensions arrive switched off. Turn on the ones you want; each one can be turned
off or removed at any time from the same screen.
 
Requires Kav 5.2 or newer (Best Seat needs Kav 5.2.5 or newer; My Journeys, Rush and Wake Me Up need Kav 5.3 or newer).
 
## Extensions
 
| Extension | What it does |
|---|---|
| **Almost Shabbat** | On Friday and holiday-eve trips, shows how close to candle lighting or sunset you'll arrive. A card on the trip's page has the times and the parsha. |
| **Best Seat** | Tells you which side of the bus or train to sit on for shade or for sun, worked out from the real road. On long rides, it says where to switch sides. |
| **Carry Their Light** | On long rides, meet one of Israel's fallen heroes through their sticker from Drishat Shalom. Tap to read their full story. |
| **My Journeys** | Keeps the trips you take in Kav: distance, lines, stops, a map and records. Weekly, monthly and yearly recaps play like a story you can share. |
| **Rush** | Finds buses you can still catch if you jog or run to the stop. During a trip, it looks for sooner connections at transfers. |
| **Soldiers** | Pay with Zuzu: Kav's Pay buttons open the Zuzu app. Also, your choger or Tzav 8 full screen at full brightness at train stations and central bus stations, and Stay awake reminders on rides. |
| **Wake Me Up** | Rings before your stop, and before your line arrives, and keeps ringing until you stop it. Sleep on the bus without missing your stop. |
| **Weather** | The IMS forecast for each place on your trip, any IMS warning under each search result, and the weather now at each stop. |
| **Yair's games** | Small games in a floating window while you ride, with navigation still in view. |
 
## Themes
 
Apply a theme in Kav under **Settings → Look**. Only one theme is on at a time; choose "Kav" there to go back to Kav's own look.
 
| Theme | What it does |
|---|---|
| **Handwritten** | Kav exactly as it is, with all its text in handwriting, in Hebrew and English. |
| **Rashi Script** | Kav exactly as it is, with every Hebrew letter in Rashi script (כתב רש״י). Everything else stays in Kav's own font. |
| **Scribe Script** | Kav exactly as it is, with Hebrew in Rashi script and English and numbers in American cursive (כתב הסופר). |
 
## Credits
 
- None of this would've been possible without [Noam](https://github.com/ImNoammm). Thank you Noam for creating [Kav](https://github.com/ImNoammm/Kav), a superb transit app, for opening it up to extensions, and for assisting with porting some of the older extensions to Kav's API 5 ([issue #1](https://github.com/yair-654/yairs-kav-extensions/issues/1)). 
- [Drishat Shalom](https://stickers.org.il) (דרישת שלום), a project of [HILMA](https://hilma.tech) and [Yad Labanim](https://yadlabanim.org): every hero in Carry Their Light comes from their site, and each story opens on Drishat Shalom's own pages, inside Kav. Visit the site, write to the families, and add the stickers you see.
- [Hebcal.com](https://www.hebcal.com) — thank you to Hebcal for its free API, which gives Almost Shabbat its candle-lighting and sunset times and the parsha.
- [Central Bureau of Statistics](https://www.cbs.gov.il) — its list of localities in Israel lets Almost Shabbat find the locality nearest your destination, and Weather and My Journeys name the town or village of each stop, on your phone.
- [Israel Meteorological Service (IMS)](https://ims.gov.il) — thanks to the IMS for its free public API, which powers the Weather extension's forecasts.
- [NOAA's Global Monitoring Laboratory](https://gml.noaa.gov/grad/solcalc/), whose solar calculator formulas Best Seat uses to place the sun.
- [Playpen Sans Hebrew](https://github.com/TypeTogether/Playpen-Sans) by TypeTogether, the font of Handwritten (made a little thinner for Kav).
- [Noto Rashi Hebrew](https://github.com/notofonts/hebrew) by the Noto Project, the font of Rashi Script (its Hebrew letters only).
- [Open Sans](https://github.com/googlefonts/opensans) by the Open Sans Project, Kav's own font, which Rashi Script keeps for everything but Hebrew.
- [Playwrite US Trad](https://github.com/TypeTogether/Playwrite) by TypeTogether, the English font of Scribe Script, joined with Noto Rashi Hebrew for its Hebrew (both adjusted for Kav).
- ["Voyage"](https://freemusicarchive.org/music/atch/single/voyage-1) by Atch, under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), shortened: the song in My Journeys' recaps.
- [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors and [Protomaps](https://protomaps.com): the map Kav keeps on your phone, which My Journeys draws your rides on.
- [Natural Earth](https://www.naturalearthdata.com): the outlines of the sea and lakes in My Journeys' recaps, and on its map when Kav's own map isn't saved on your phone.
- Israel's Ministry of Transport: its public timetable, for how each town's name is written in My Journeys and Weather.
## Issues and feedback
 
Found a bug or have a suggestion? Please open an issue:
[github.com/yair-654/yairs-kav-extensions/issues](https://github.com/yair-654/yairs-kav-extensions/issues)
 
Problems with these extensions belong here — not to Kav or its developers.
 
## Disclaimer
 
These extensions are provided **as is**, without warranty of any kind, express or
implied, including but not limited to the warranties of merchantability, fitness for
a particular purpose, and non-infringement.
 
Forecasts, candle-lighting and sunset times, the heroes' stories, and other data shown by
the extensions come from third-party sources (the Israel Meteorological Service, Hebcal.com,
Drishat Shalom and others) and may be incomplete, delayed, or inaccurate. **Do not rely on
them for safety-critical decisions.**
 
Weather shows the forecast for the IMS place nearest each stop, which can be a few kilometres
away, and IMS warnings only for land areas. For official warnings, check ims.gov.il.
IMS blocks some VPN servers; when Weather can't reach IMS, it says so and tries again as soon
as your connection changes. If you use an ad blocker or content filter that checks secure
traffic (such as AdGuard's HTTPS filtering, NetFree, Rimon or Etrog), Weather also trusts the
certificates you installed on your phone yourself, only for its own connections to ims.gov.il.
Weather also includes the public security certificate IMS's website uses, because phones with
Android 13 or older may not know it; it too is only used for connections to ims.gov.il.
 
Almost Shabbat's times are calculated for the locality nearest your destination and are
approximate: customs differ between communities, and arrival times depend on live data
that can change. If in doubt, ask your local rabbi.
 
Rush's jogs and runs are estimates, and catching a bus with one is a gamble: buses can
come early, traffic lights can hold you up, and you may be slower than the speeds you set.
**Always run safely**: on the pavement, crossing only on green, with your phone in your
pocket, and watching out for people and obstacles in your way. No bus is worth getting hurt for.
 
Wake Me Up depends on your phone's GPS, Kav's live arrival times and Android letting it
ring, and any of these can fail or be late: GPS can drop underground, live data can lag,
and silent mode or Do Not Disturb can hold back its vibration. **Don't rely on it as your
only way to get off at the right stop**, especially on a last bus or train.
 
My Journeys' distances, and any trip from before you installed it, are estimates, and a trip
you didn't Start isn't counted. Don't use it as proof of travel or to claim expenses. Its trips
are only on your phone and aren't in Kav's own backup, so back them up from its page before you
change phones or remove it.
 
Each extension runs its own Android code inside Kav with the permissions Kav has.
Installing and enabling these extensions is entirely at your own risk. The developer
assumes no responsibility or liability whatsoever — direct or indirect, actual or
consequential — for any damages, losses, or inconvenience arising from the use of,
or inability to use, these extensions, including any decisions made based on the
information they display.
 
## License
 
GPL-3.0. See [LICENSE](LICENSE).
 
The fonts in `extensions/handwritten/fonts/`, `extensions/rashi/fonts/` and `extensions/scribe-script/fonts/` are under the SIL Open Font License 1.1, not GPL-3.0. Each font's license is in `OFL.txt` beside it.
 
The song in `extensions/my-journeys/music/` is under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), not GPL-3.0.
