# Testing the Suunto import

Thank you for helping! With this feature, workouts you record on your Suunto watch reach FitPub
automatically. You don't install anything on the watch: FP Client gets them from your Suunto
account, through FP Client's relay. Setup takes about five minutes. After that you just go for a
short walk.

> Suunto support is very experimental. FP Client uses Suunto's developer access for now, which
> allows only a few workouts a week for everyone together, so only a handful of testers can try it
> at a time. Until that changes, FP Client can't even call itself "compatible with Suunto". The
> card is hidden and you switch it on yourself (step 3).

**What you need**

- A Suunto watch that syncs to the **Suunto app** on your phone
- A Suunto account (you create it in the Suunto app)
- An Android phone
- A FitPub account

If something goes wrong at any step, don't worry. Write to the group (step 1) and tell us at which
step you got stuck.

---

## Step 1: Join the tester group

Open **<https://groups.google.com/g/fp-client>** and click **Join group**.

Use the **same Google account as the Play Store on your phone**. Google Play lets you into the test
only through this group. News and new versions are also announced in the group, and this is where
you ask questions and report results. The group address is **fp-client@googlegroups.com**.

## Step 2: Get the test version of FP Client

You need FP Client **4.6.0** or newer.

1. On your phone, open **<https://play.google.com/apps/testing/com.fpclient.android>** and tap
   **Become a tester**. If the page says you can't join, wait a few minutes after step 1 and
   try again.
2. Open FP Client in the Play Store and install it, or update it if you already have it.
   The test version can take an hour or so to appear.
3. Open FP Client, sign in to FitPub and allow notifications.

## Step 3: Switch on Suunto testing

1. In FP Client, go to **Settings → About**.
2. Tap the line **Version 4.6.0 (…)** seven times. A short message says **Suunto testing on**.
   From version 4.6.1, a line under the version also says that Suunto testing is on.

Seven more taps switch it off again (**Suunto testing off**). Once Suunto is connected, the card
stays visible even with testing off.

## Step 4: Add your Suunto watch

1. Go to **Settings → Watches**. You'll see the **Suunto (experimental)** card.
2. Read the note that FP Client's relay receives your Suunto workouts and passes them to your
   FitPub account with a "Suunto [watch model]" note, and tick the box.
3. Tap **Connect Suunto**. A browser tab opens Suunto's sign-in page. Sign in with your Suunto
   account and allow access.
4. You return to FP Client with the message **Suunto linked**. The card says **Connected**.

Your FitPub login never leaves the phone, and your Suunto password goes only to Suunto. Your
Suunto username stays with the relay: it never reaches FitPub or the activity description.

Only workouts synced **after** you connect are imported. Older workouts stay in the Suunto app.

## Step 5: Choose who sees your workouts

Imported workouts get your **default visibility** from **Settings → Privacy**, which is
**Only me** unless you change it. Keep it for the test if you like. You can change each activity
on FitPub later.

## Step 6: Turn on instant delivery

Without this step FP Client only looks for new workouts about every 15 minutes, and Android can
stretch that to an hour when the phone is idle.

1. Go to **Settings → Notifications**. In the **Mailbox push** card, tap **Enable mailbox push**.
2. In the same card, switch on **Deliver instantly through ntfy**. You don't need to fill in
   anything. **Status** should say it is connected.
3. If the card says battery optimization is enabled, tap **Battery settings** and allow FP Client
   unrestricted use. Otherwise Android may close the connection when the screen is off.

If your FitPub server has push switched off, skip this step and use **Sync now** in the Suunto card
when you don't want to wait.

## Step 7: Record and check

1. Record a short workout on the watch, 5–10 minutes is enough, and save it.
2. Let it sync to the Suunto app, as you normally do.
3. Wait a little. With instant delivery on (step 6) the workout usually arrives within seconds
   after the Suunto app has synced it. If it doesn't arrive, tap **Sync now** in the card and tell
   us.
4. You get a notification **Suunto activity imported to FitPub**. On FitPub, the activity's
   description is **Suunto** followed by your watch model.

## Step 8: Tell us how it went

Write to the group:

- your watch model and phone,
- whether the workout arrived by itself and how long it took,
- whether instant delivery was on,
- whether the map, distance, time, heart rate and activity type look right,
- anything the card showed in red.

## Removing your Suunto watch

**In FP Client (recommended):** go to **Settings → Watches**, tap **Disconnect** in the Suunto card
and confirm. FP Client's relay forgets your Suunto access, tells Suunto, and deletes anything still
waiting. Workouts already on FitPub stay; delete them on FitPub if you want them gone.

**In the Suunto app:** you can also remove FP Client from the partner services connected to your
Suunto account. Suunto doesn't tell the relay about it right away: the relay checks its access
once a day, and the card then says **Suunto ended the connection. Connect again to resume
imports.** If you do it this way, please tell us in the group how long it took. We haven't tested
this path yet.

To hide the card afterwards, tap the version in **Settings → About** seven times again.
