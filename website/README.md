# NextLaga landing page

Static, dependency-free showcase site for the app. Two languages (EN/ID toggle in the nav).

## Host it

Any static host works — no build step. Serve the whole folder (keep `screens/`, `crests/`,
`leagues/` and the APK next to `index.html`):

- **Netlify / Vercel:** drag this folder onto the dashboard.
- **GitHub Pages:** push the folder contents to a `gh-pages` branch.
- **Your own VPS:** copy to the nginx root, e.g.
  `sudo cp -r website/* /var/www/nextlaga/` and point a server block at it.

## Notes

- The "Download APK" buttons link to `NextLaga-v1.2.1.apk` **relative to index.html** —
  when you bump versions, replace that file (or update both `href`s in index.html).
- The WIB clocks in the hero and phone mockup are real — they tick in Asia/Jakarta time.
- The EN/ID toggle stores the choice in `localStorage` and swaps every translated string
  (the `data-i18n` attributes + the dictionary at the bottom of `index.html`).
- Fixture data on the page is illustrative; the app itself pulls live data from your own
  self-hosted caching proxy (never referenced by name on the public site).
- `site-assets.js`, `dl-missing.js` and `crest-map.json` are one-off asset fetch helpers
  (league logos + club crests) — safe to delete, kept for future re-runs.
