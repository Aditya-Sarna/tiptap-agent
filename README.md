# Tip Tap

**Say what you want. Tip Tap checks every app, finds the cheapest deal and fills it all in. You only press Pay.**

> "Cheapest cab to the airport"
> → checks Uber, Ola and Rapido → "Rapido Auto is ₹142, the cheapest. Set it up?" → "Yes"
> → opens Rapido with the ride selected → **you press Book.**

Tip Tap is an open-source Android voice agent. It uses Android's Accessibility Service to work inside
the apps already on your phone, signed in as you, so it sees the real prices, including surge and offers.
Claude reads each screen and decides what to tap next.

## Why

Comparing cab and food prices means opening three or four apps and typing the same thing into each.
For many people, including older users and first-time smartphone users, that is hard enough that they
just pay whatever the first app says. Tip Tap does the tapping for them.

## Safety first

- **It never pays.** `SafetyGuard` blocks every book, confirm, request and pay button in code, whatever the model says.
  You always press the final button yourself.
- **It only sees the apps it supports.** The accessibility service is limited to Uber, Ola, Rapido, Swiggy and Zomato.
- **No passwords.** If an app asks for a login or OTP, Tip Tap stops and tells you.
- Screen contents of those apps are sent to the Claude API while a task runs. Nothing is stored by Tip Tap.

## Status: early prototype

| Works on paper (needs testing on real phones) | Not done yet |
|---|---|
| Cab fare comparison across Uber, Ola, Rapido | Hindi / regional languages |
| Food comparison by final cart total on Swiggy, Zomato | Floating progress bubble |
| Prefill the chosen option, stop before payment | Cleaning up carts left behind |
| Voice in, spoken replies, voice "yes" to confirm | Speed: one model call per step, about 1 minute per app |

## How it works

```
🎤 voice / text ─► DealAgent ─► for each app:
                                  AppAgent loop:
                                    screen as numbered elements ─► Claude ─► tap / type / scroll
                                    (SafetyGuard checks every tap)
                                  ─► report_options(prices)
                   sort by price ─► you pick ─► AppAgent prefills ─► stops before payment ✋
```

## Run it

See [CONTRIBUTING.md](CONTRIBUTING.md#run-it-first). In short: open in Android Studio, put
`ANTHROPIC_API_KEY=...` in `local.properties`, run on a phone, turn on the accessibility service.

The API key is built into the app, which is fine for running it on your own phone. Don't publish an APK
with your key inside; a shared build would need a small backend that holds the key.

## A note on app terms

Tip Tap acts on your behalf, in your own signed-in apps, and leaves the final decision to you.
Some apps' terms restrict automated use. It is a personal-use research prototype: use it on your own accounts,
at your own judgement, and don't use it for scraping or at scale.

## License

[MIT](LICENSE)
