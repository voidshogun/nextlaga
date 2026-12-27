UA='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'
URLS=(
  'https://site.api.espn.com/apis/site/v2/sports/soccer/eng.1/scoreboard?dates=20261226&limit=200'
  'https://site.web.api.espn.com/apis/site/v2/sports/soccer/eng.1/scoreboard?dates=20261226&limit=200'
  'https://sports.core.api.espn.com/v2/sports/soccer/eng.1/scoreboard?dates=20261226&limit=200'
  'https://cdn.espn.com/core/soccer/scoreboard?dates=20261226&league=eng.1'
)
for u in "${URLS[@]}"; do
  host=$(echo "$u" | sed -E 's|https://([^/]+)/.*|\1|')
  c_bare=$(curl -s -o /dev/null -w '%{http_code}' --max-time 12 "$u")
  c_ua=$(curl -s -o /dev/null -w '%{http_code}' --max-time 12 -H "User-Agent: $UA" -H 'Accept: application/json' "$u")
  echo "$host -> bare:$c_bare ua:$c_ua"
done
echo "--- body of first failing call with UA ---"
curl -s --max-time 12 -H "User-Agent: $UA" "${URLS[0]}" | head -c 300
echo
