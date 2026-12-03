# Yair's Kav Extensions
 
Extensions and themes for [Kav](https://kavapp.link), the transit app for Israel.
Written and published independently — not affiliated with, endorsed by, or supported by Kav.
 
[![Add to Kav](https://kavapp.link/img/add-to-kav.svg)](https://kavapp.link/add-source?github=yair-654/yairs-kav-extensions)
 
## Add to Kav
 
Tap the button above, or add the source by hand in Kav:
**Settings → Extensions → Sources → +** and enter `https://github.com/yair-654/yairs-kav-extensions`.
 
Extensions arrive switched off. Turn on the ones you want; each one can be turned
off or removed at any time from the same screen.
 
Requires Kav 5.2 or newer (Best Seat needs Kav 5.2.5 or newer).
 
## Extensions
 
| Extension | What it does |
|---|---|
| **Almost Shabbat** | For trips arriving on the afternoon before Shabbat or a holiday: a line under each search result saying how close you'll arrive to candle lighting (or sunset, your choice), a card on the trip's page with candle lighting, sunset and the parsha, a line under navigation's step dots as sunset nears, and, with "Follow your trips" on, a notification if a delay brings your arrival closer. Times are for the locality nearest your destination, and only that locality is sent to Hebcal — never your exact destination. |
| **Best Seat** | Which side of the bus or train to sit on for shade, or for sun. During a trip, a line in navigation's Wait for and Ride cards ("Shade: left side, facing forward"), worked out from the ride's real road and where the sun will be along the way. Says where to switch on long rides that change sides. Shade, sun, or summer shade and winter sun. Optional notifications as your bus nears and when to switch sides (need "Follow your trips"). Worked out on your phone, without your location. Needs Kav 5.2.5 or newer. |
| **Carry Their Light** | On a long bus, train or light rail ride, meet one of Israel's fallen through their sticker from [Drishat Shalom](https://stickers.org.il): a card under navigation's step dots with their name and their words, which opens their full story on Drishat Shalom's own site, inside Kav. With "Follow your trips" on, the hero also waits on Home, with an optional notification 2 minutes in. One hero per trip or one on every long ride, optionally on long waits too; on Yom HaZikaron, every ride of 5 minutes or more. Keep the heroes you met, add a home screen widget with a different hero every day, and add the stickers you see to Drishat Shalom. It talks only to stickers.org.il; your trips and location are never sent anywhere. |
| **Rush** | In a hurry? Rush finds buses you can still catch if you jog or run to the stop. When a run gets you there at least the time you choose sooner (5 minutes unless you change it), a small Rush chip appears under the time and sort of a "leave now" search; tap it to put those routes first, with jogs in amber, runs in red, and how much time you'd have to spare. During a trip it can check before each transfer whether running gets you on an earlier connection, and when Kav warns you'll miss a transfer, it says whether a run still makes it. It works only for "leave now" searches without stops on the way. You set your own speeds; everything stays on your phone. |
| **Soldiers** | For soldiers and reservists: Kav's Pay buttons can open Zuzu instead; your choger or Tzav 8 opens full screen at full brightness for train security, from Home, a home screen widget, or a button over navigation's map at train and light rail stations; and optional stay-awake reminders sound every few minutes of a ride. Everything is kept on your phone — no location, no data sent anywhere. |
| **Wake Me Up** | Fall asleep on the bus without missing your stop. On every ride of a trip you start in Kav — bus, train or light rail, transfers included — Wake Me Up rings as you get close to the stop where you get off, and keeps ringing until you stop it: tap a button, hold it for 2 seconds, or type a number shown on screen. Choose any mix of an alarm sound (at your own alarm volume), nonstop vibration, filling the whole screen, and opening Kav over other apps. Without GPS, it rings at Kav's live arrival time. If you're clearly still on board well past your stop, it tells you that you missed it. Needs "Follow your trips" on; its page lists anything else your phone still needs to allow. Nothing shows over the lock screen, your location is never saved or sent anywhere, and it never changes your volume. |
| **Weather** | The weather on your trip, from the Israel Meteorological Service (ims.gov.il): a one-line summary and any IMS warning under each search result, the forecast at each place you get on, off or walk on the trip's page and map, and the weather now at the top of a stop's departures. You choose which conditions matter, in what order, and your units. Only the nearest forecast place is sent to IMS, never your location or route. |
| **Yair's games** | Small games for your ride, from a bubble that floats over Kav: Bus 2048 (merge your way from a scooter to a rocket, and on into space), Bendy bus snake, Bus hop and Bus wash. The game window covers only part of the screen, so navigation stays in view; drag it anywhere, and pinch or use − and + to zoom. Each game has an ⓘ with how to play, and your games and best scores are kept. The bubble shows on every screen while you're on a trip, only in navigation, or always, your choice (the first two need "Follow your trips"); a long press hides it until your next trip. Optionally, a game pauses a few minutes before your bus comes and before your stop. X or Back closes a game at once. Everything stays on your phone; nothing is sent anywhere. |
 
## Themes
 
Apply a theme in Kav under **Settings → Look**. Only one theme is on at a time; choose "Kav" there to go back to Kav's own look.
 
| Theme | What it does |
|---|---|
| **Handwritten** | Kav exactly as it is, with all its text in handwriting, in Hebrew and English. |
| **Rashi Script** | Kav exactly as it is, with every Hebrew letter in Rashi script (כתב רש״י). English and numbers stay as they are. |
 
## Credits
 
- None of this would've been possible without [Noam](https://github.com/ImNoammm). Thank you Noam for creating [Kav](https://github.com/ImNoammm/Kav), a superb transit app, for opening it up to extensions, and for assisting with porting some of the older extensions to Kav's API 5 ([issue #1](https://github.com/yair-654/yairs-kav-extensions/issues/1)). 
- [Drishat Shalom](https://stickers.org.il) (דרישת שלום), a project of [HILMA](https://hilma.tech) and [Yad Labanim](https://yadlabanim.org): every hero in Carry Their Light comes from their site, and each story opens on Drishat Shalom's own pages, inside Kav. Visit the site, write to the families, and add the stickers you see.
- [Hebcal.com](https://www.hebcal.com) — thank you to Hebcal for its free API, which gives Almost Shabbat its candle-lighting and sunset times and the parsha.
- [Central Bureau of Statistics](https://www.cbs.gov.il) — its list of localities in Israel lets Almost Shabbat find the locality nearest your destination, on your phone.
- [Israel Meteorological Service (IMS)](https://ims.gov.il) — thanks to the IMS for its free public API, which powers the Weather extension's forecasts.
- [NOAA's Global Monitoring Laboratory](https://gml.noaa.gov/grad/solcalc/), whose solar calculator formulas Best Seat uses to place the sun.
- [Playpen Sans Hebrew](https://github.com/TypeTogether/Playpen-Sans) by TypeTogether, the font of Handwritten (made a little thinner for Kav).
- [Noto Rashi Hebrew](https://github.com/notofonts/hebrew) by the Noto Project, the font of Rashi (its Hebrew letters only).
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
 
Each extension runs its own Android code inside Kav with the permissions Kav has.
Installing and enabling these extensions is entirely at your own risk. The developer
assumes no responsibility or liability whatsoever — direct or indirect, actual or
consequential — for any damages, losses, or inconvenience arising from the use of,
or inability to use, these extensions, including any decisions made based on the
information they display.
 
## License
 
GPL-3.0. See [LICENSE](LICENSE).
 
The fonts in `extensions/handwritten/fonts/` and `extensions/rashi/fonts/` are under the SIL Open Font License 1.1, not GPL-3.0. Each font's license is in `OFL.txt` beside it.
 
