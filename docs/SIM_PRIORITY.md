# SIM Call Priority

> **Status: NOT COMPLETE.** The app's side has been tried with simulated calls on emulators. What real operators do, and what callers hear, has not: see [Trying it on real phones](#trying-it-on-real-phones).

You are on a normal SIM call with your partner and somebody else rings: the partner's call ends by itself, and the new one can get through. This page is for whoever works on the code. It is a separate feature from [calls over the internet](CALLING.md), which it neither uses nor changes.

## What it needs

Android shows a SIM call's number, and lets one particular call be ended, only to the phone's **Phone app** (the default dialler role). So the app has to be that while the feature is on, and then every SIM call rings and shows in it.

- The parts that make the app a Phone app, `SimCallService` and `SimDialActivity`, are switched off in the manifest. `SimRole` switches them on when the owner turns the feature on, just before Android asks them about the role, and off again when no pair uses it any more. The app then stops being the Phone app.
- **Which Phone app follows is Android's choice**, and need not be the one its owner had before: an app can neither ask who that was nor put it back. So the settings page has a row that opens Android's list of default apps, a dialog says so before the feature is turned off, and a notification says it afterwards, which also covers a pair being unlinked.
- **Android gives its Phone app permissions, and takes them back.** From Android's own list this app gets those its manifest asks for: calls, microphone, camera and, from Android 13 on, notifications. When the app stops being the Phone app, those its owner hadn't allowed separately go again, and Android closes the app to do that, music included. Seen on Android 16; on Android 10 the app stayed open. That is why the dialog comes first.
- Nothing else in the app asks for the role, internet calls least of all.
- It needs a phone with a SIM and Android 10 or later, which is where the role came in. On others the page says so. A caller's name in the *contacts* comes from `getContactDisplayName()`, which is there from Android 11 on. On Android 10 the page shows the partner's name in the app, or else the name the operator sends along (`getCallerDisplayName()`, from Android 6 on), or else the number.
- It needs **Call Waiting on the SIM of the phone with the app**, the one that gets the second call. The partner's SIM doesn't matter. The mobile operator provides it, and it can be off. Without it a second caller hears busy or goes to voicemail, and the phone, and so the app, never learns of the call. Nothing in an app can change that.

## Setting it up

It is optional and off by default. Settings → Calls lists it, next to the switch for calls over the internet; so does the partner room, under ⋯. Turning it on for the first time asks for the partner's number, once:

1. The system's contact picker returns the one row that was tapped. The app has no permission to read contacts, and doesn't ask for it. The number can be typed instead.
2. The number is put in E.164 form (`+919876543210`), shown masked, and saved only after "Yes, save".
3. Android asks about the Phone app. Its question lists what a Phone app may be given, contacts and SMS among it; this app's manifest asks for neither, so it gets neither. After "Don't ask again" Android says no by itself, and the page sends its owner to the default apps instead.

It isn't asked again until the number is removed, the pair unlinked, or the file can't be read any more. If another app becomes the Phone app, the page says "Paused"; nothing pops up. Each phone needs the *other* one's number, so both people set it up for themselves.

## Where the number is

`SimNumbers` keeps it under the permanent pair id, never the code of a listening room. The file is encrypted with a key in the Android Keystore and lies outside backups. It isn't sent to the server, put in a push or written to a log. `PartnerRepository.forget`, through which every unlinking goes, removes it.

## The daily timer

Without it the feature is on all the time. With it, on between two times of day, every day, by the phone's clock; `SimHours`, which may go over midnight. It starts as 9:00 to 18:00.

There is no alarm behind it. `SimPhone` looks at the time a second call came in, and ends nothing outside the hours. So it can't be late, survives restarts, and costs no battery. The app **stays the Phone app** outside the hours too: Android gives that role only after asking its owner each time.

## When a call is ended

`partnerCallToEnd` in [SimPriority.kt](../app/src/main/kotlin/com/sanayu/music/sim/SimPriority.kt) decides, and `SimPriorityTest` spells it out. All of this has to be true:

- there are exactly two calls, both over a SIM (see [below](#is-it-a-sim-call));
- the timer, if there is one, was on when the second call came;
- one is being talked in, and its number is known, not withheld, and exactly the one saved for a pair that is linked and has the feature on;
- the other is ringing, began to while the partner's was already being talked in, and isn't the partner again;
- neither is an emergency call or a conference.

Otherwise nothing is ended. It works without internet. That a pair is still linked is therefore what the phone last heard from the server; turning the feature on asks the server first when it can. Any other caller counts, also a withheld number, one that isn't in the contacts, or spam. Only calls that Android itself turns away, such as those from blocked numbers, don't: it never tells the Phone app of them.

`MakeWay` applies this to the news of the calls in whatever order it comes, and ends a call once. The new call isn't answered: it goes on ringing until its owner decides.

## Is it a SIM call?

Android hands its Phone app every call that goes through Telecom, also those other apps make over the internet, unless they show them themselves. All of them are shown and can be answered and ended by hand. Only SIM calls can make way or be made way for:

- `Call.Details.getAccountHandle()` → `TelecomManager.getPhoneAccount()` → `CAPABILITY_SIM_SUBSCRIPTION`, and a `tel:` address.
- No handle, no account, or an exception means "not a SIM call", and then nothing is ended. Names and ids of accounts are never looked at.
- **No `READ_PHONE_NUMBERS`.** Apps for Android 12 and later need it for `getPhoneAccount()`, but not the Phone app: `TelecomServiceImpl.canGetPhoneAccount` lets the default dialler through first. Read in the sources of Android 12 to 16; 10 and 11 ask for nothing. If the role is lost, the answer is an exception, and nothing is ended.

VELMUSIC's own internet calls are *self-managed* and aren't given to `SimCallService` at all.

A number that comes without its country is taken to be from the country of the SIM, or the phone's first SIM when Android won't say which. With two SIMs from different countries a partner's number may then not be recognised; their call goes on.

## Being the Phone app

`SimPhone` holds the calls and `SimCallScreen` shows them: answering, declining, hold, swap, merge, mute, speaker and headsets, keypad tones, choosing a SIM. `SimDialActivity` is the keypad. Android itself rings, keeps the call log, shows missed calls, and puts emergency calls on its own Phone app's screen. Missing on purpose: contacts, call history, visual voicemail, video calls and blocking; the phone's own apps for these go on working.

## Trying it on real phones

**This has not been done yet, and the feature isn't finished until it has.** An emulator's calls show that the app does what it should with what Android tells it. They say nothing about Call Waiting, or about what a caller hears: that is up to the operator.

It takes three phones with working SIMs: A with the app, B the partner's, C anybody's. Dial `*#43#` on A, the phone that gets the second call, to see whether Call Waiting is on (`*43#` turns it on, with most operators). Turn the feature on on A with B's number, and connect A to a computer:

```
adb logcat -s Sim
```

The log shows what came when, and whether a call was the partner's, but no numbers. Only debug builds write it. With a release build, go by what the phones show and play.

| Step | What should happen | What to write down |
| --- | --- | --- |
| B calls A, A answers, C calls A | B's call ends, C's goes on ringing on A and isn't answered by itself | what C hears, before and after: ringing, busy or an announcement |
| The same, but A called B | the same | the same |
| A answers C | the two hear each other | |
| A talks to C, B calls | nothing is ended | |
| C calls with the number withheld | B's call ends | |
| C isn't in A's contacts | B's call ends | |
| C is a number that Android marks as spam | B's call ends | whether the phone rings for it at all |
| C is blocked on A | nothing is ended | what C hears |
| Call Waiting off (`#43#`), C calls | nothing on A | what C hears |
| 4G calling (VoLTE) on, then off | the same both times | |
| Two SIMs in A: B on one, C on the other | depends on the phone | whether C's call arrives at all |
| All of the above with the phones' parts changed: B has the app and A is the partner | the same on B | the same |
| Feature off, C calls during B's call | the phone's own app, nothing is ended | which Phone app Android chose |

## What can be seen of a ringing call

Android decides that by what the phone's owner allows, and the app doesn't go round it. The phone rings in each case: Android does that itself.

| Allowed | Unlocked | Locked |
| --- | --- | --- |
| Everything | a banner over the app that is open | the call's page |
| No full-screen notifications (Android 14 and later) | a banner | a notification, but the screen stays dark until its owner turns it on |
| "Incoming SIM calls" off or silent | nothing, unless this app is open or gets opened: then the call's page | nothing |
| All notifications off, up to Android 12 | the same | nothing |
| All notifications off, or `POST_NOTIFICATIONS` denied, from Android 13 on | a banner | the call's page |

In the second, third and fourth case the settings page says so, and a tap leads to the right one of Android's settings. The last is Android's own exception for the notification of a call that is really going on (`isCallNotification` in `NotificationManagerService`).

The owner can't turn an app's notifications off while it is the Phone app: Android greys the switches out. They are off only when they were before. From Android 13 on, becoming the Phone app also grants `POST_NOTIFICATIONS`, to whoever had denied it as well; that is Android's doing, too. This was seen on emulators with Android 10 and 16, the rest of the table included; phone makers may differ.

Whether the partner's call makes way has nothing to do with any of this.

## Reading the own SIM's number

`SubscriptionManager.getPhoneNumber` (Android 13) was looked into and left out. It needs `READ_PHONE_NUMBERS`, is often empty or out of date, and gives the *own* number, while this phone needs the partner's. Using it would mean sending phone numbers through the server.

## Google Play

An app that asks for the Phone app role must have calling as a core function under Play's rules. Check that before publishing there.
