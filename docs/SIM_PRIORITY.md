# SIM Call Priority

> **Status: NOT COMPLETE.** The app's side has been tried with simulated calls on emulators. What real operators do, and what callers hear, has not: see [Trying it on real phones](#trying-it-on-real-phones).

You are on a normal SIM call with your partner and somebody else rings: the partner's call ends by itself, and the new one can get through. This page is for whoever works on the code. It is a separate feature from [calls over the internet](CALLING.md), which it neither uses nor changes.

## Two ways of doing it

**Beside the phone's own Phone app** is what the app offers. The Phone app its owner likes goes on ringing and showing every call; this app only makes the partner's call end.

- `SimRole` asks Android to make this the **caller ID app** (`ROLE_CALL_SCREENING`). Android then tells `SimScreeningService` the number of a call before it rings, and of one that is dialled. Every call is let through.
- Android lets such an app end the call that is *being talked in* (`TelecomManager.endCall()`), but not point at one. In the sources of Android 10, 13 and 16 that is the active call for as long as there is one, also while another rings. So nothing is ended unless `BesideCalls` is sure that the only call there is, is the partner's.
- It takes three permissions, asked for when the feature is turned on and not before: `READ_PHONE_STATE` to know that a call is on, `ANSWER_PHONE_CALLS` to end one, and `READ_CONTACTS`, because Android keeps callers who are in the contacts from a caller ID app that may not read them. The app never reads the contacts.
- Only one app can be the caller ID app. If that was Truecaller, it stops showing who is calling, unless it is the Phone app as well.
- Both parts, `SimScreeningService` and `SimStateReceiver`, are off in the manifest until the feature is turned on, and off again when no pair uses it.

**As the Phone app itself** is how it worked up to 1.1.3. Whoever turned it on then keeps that until they tap "Use my own Phone app again", and nobody is asked for it any more. See [Being the Phone app](#being-the-phone-app).

| | Beside the Phone app | As the Phone app |
| --- | --- | --- |
| Rings and shows calls | the owner's own Phone app | this app |
| Second caller withholds the number | **nothing is ended**: Android doesn't tell a caller ID app of it | the partner's call ends |
| After such a call, or a third one | nothing is ended until the phone is idle again | goes by the calls there are |
| Partner's phone is still ringing after being dialled | the call to them ends too: it can't be told from one being talked in | nothing is ended |

## What it needs

- A phone with a SIM and Android 10 or later. On others the page says so.
- **Call Waiting on the SIM of the phone with the app**, the one that gets the second call. The partner's SIM doesn't matter. The mobile operator provides it, and it can be off. Without it a second caller hears busy or goes to voicemail, and the phone, and so the app, never learns of the call. Nothing in an app can change that.
- For an app that wasn't installed from a store, Android may refuse with "App was denied access". Its owner can allow it: the app's page in Android's settings, ⋮, "Allow restricted settings". The page explains that after a refusal and opens that page. The app doesn't go round it.

## Setting it up

It is optional and off by default. Settings → Calls lists it, next to the switch for calls over the internet; so does the partner room, under ⋯. Turning it on for the first time asks for the partner's number, once:

1. The system's contact picker returns the one row that was tapped. It needs no permission. The number can be typed instead.
2. The number is put in E.164 form (`+919876543210`), shown masked, and saved only after "Yes, save".
3. A page says what comes next and why, Android asks about the caller ID app, and then about the permissions. If any of it is refused, the switch stays off and a dialog says what is missing. After "Don't ask again" Android says no by itself, and the page sends its owner to the default apps instead.

It isn't asked again until the number is removed, the pair unlinked, or the file can't be read any more. If another app becomes the caller ID app, or a permission is taken back, the page says "Paused"; nothing pops up. Each phone needs the *other* one's number, so both people set it up for themselves.

## Where the number is

`SimNumbers` keeps it under the permanent pair id, never the code of a listening room. A number belongs to one pair: entering another room's number says whose it is, and moves it only after a second tap. The file is encrypted with a key in the Android Keystore and lies outside backups. It isn't sent to the server, put in a push or written to a log. `PartnerRepository.forget`, through which every unlinking goes, removes it.

## The daily timer

Without it the feature is on all the time. With it, on between two times of day, every day, by the phone's clock; `SimHours`, which may go over midnight. It starts as 9:00 to 18:00.

There is no alarm behind it. The app looks at the time a second call came in, and ends nothing outside the hours. So it can't be late, survives restarts, and costs no battery. What Android was asked to allow stays allowed outside the hours.

## When a call is ended

Beside the Phone app, `BesideCalls` decides ([BesideCalls.kt](../app/src/main/kotlin/com/sanayu/music/sim/BesideCalls.kt), `BesideCallsTest`): the partner's was the first call since the phone was idle, no other has been heard of since, somebody else's comes in, the timer is on, and Android says that a SIM call is being talked in. A silent notification then says why the call ended, and *Last call in between* on the feature's page says what became of the last one, also when nothing was ended and why.

The order goes out as soon as Android announces the new call, before the phone rings, and Android is kept waiting until the partner's call is really over, for up to three tries. A call made from this app's own sheet (`SimOwnCallActivity`) is known to be the partner's without Android announcing it. If the new call wasn't announced either, the partner's is ended when the phone rings.

**What the caller hears isn't up to the app.** When the new call reaches the phone, the operator already knows that the line is in use, and may say so. Only a call over the internet leaves the line free.

 The rest of this section, and the next, are about the app as the Phone app.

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

Android gives its Phone app permissions, and takes them back. When the app stops being the Phone app, those its owner hadn't allowed separately go, and Android may close the app to do that, music included. Which Phone app follows is Android's choice, and need not be the one its owner had before: an app can neither ask who that was nor put it back. So a dialog says so before, and a notification afterwards.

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
| C calls with the number withheld | nothing is ended (as the Phone app: B's call ends) | |
| C is in A's contacts, and then isn't | B's call ends both times | |
| C is a number that Android marks as spam | B's call ends | whether the phone rings for it at all |
| C is blocked on A | nothing is ended | what C hears |
| Call Waiting off (`#43#`), C calls | nothing on A | what C hears |
| 4G calling (VoLTE) on, then off | the same both times | |
| Two SIMs in A: B on one, C on the other | depends on the phone | whether C's call arrives at all |
| All of the above with the phones' parts changed: B has the app and A is the partner | the same on B | the same |
| Feature off, C calls during B's call | nothing is ended | |

## What can be seen of a ringing call

Only for the app as the Phone app; otherwise the phone's own Phone app shows its calls.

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
