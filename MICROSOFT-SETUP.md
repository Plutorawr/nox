# Setting up Microsoft sign-in for Nox

> **Status (2026-12-21):** Part A is done. App "Nox" is registered in the "Pluto" directory:
> - Application (client) ID: `93be1512-8165-43c0-97fd-7441f04abf6f` (already in `src-tauri/src/auth.rs`)
> - Directory (tenant) ID: `4cd44f43-e106-46bf-9785-63ca5f4c2e4a`
> - Personal Microsoft accounts only, public client flows on.
>
> **Both parts are done.** Part B was submitted on 2026-12-21 and Mojang approved it by 2026-12-23. Nothing left to do here; the steps below are kept for reference.

Minecraft only lets **approved** launchers sign players in. You do two things once:

1. **Register Nox with Microsoft** (about 10 minutes) to get a *client ID*: a public ID that tells Microsoft "this sign-in is for Nox". It is not a password or secret.
2. **Ask Mojang to approve that client ID** for Minecraft. Approval can take days or weeks, so do this early.

Until Mojang approves, Nox can show the sign-in code and get as far as Xbox, but the last step (Minecraft) will be refused with "not approved yet".

---

## Part A: Register the app (Microsoft Entra / Azure)

1. Open **https://portal.azure.com** and sign in with your Microsoft account.
   - A plain personal Microsoft account can't register apps any more: Azure shows "The ability to create applications outside of a directory has been deprecated". You first need a *directory* (Microsoft's word for an organization space). The usual way is **signing up for Azure** (free account) at https://azure.microsoft.com/free; Microsoft asks for a phone number and a card to confirm who you are. Registering an app costs nothing. Afterwards, sign in to the portal again and continue below.
2. In the search bar at the top, type **App registrations** and open it.
3. Click **+ New registration**.
   - **Name:** `Nox`
   - **Supported account types:** choose **Personal Microsoft accounts only**
   - **Redirect URI:** choose **Public client/native (mobile & desktop)** and enter `http://localhost`
     (After you sign in, Microsoft sends your browser back to this address: Nox itself, on your own PC.)
   - Click **Register**.
4. You land on the app's **Overview** page. Copy these two values into a note:
   - **Application (client) ID**
   - **Directory (tenant) ID**
5. In the left menu, open **Authentication**. Scroll to **Advanced settings** → **Allow public client flows** → set it to **Yes** → **Save**.
   (Nox runs on people's own PCs and has no secret of its own; this switch allows that.)

## Part B: Ask Mojang for Minecraft access

1. Open **https://aka.ms/mce-reviewappid** (Mojang's "Minecraft API access" form).
2. Fill it in with your details and the two IDs from Part A. If it asks:
   - **App name:** Nox
   - **What it does:** "A minimal desktop launcher for Minecraft: Java Edition. Players sign in with their Microsoft account (device code sign-in) to launch the game with their own profile and skin."
   - **Website:** if you don't have one, ask me and we'll decide what to put.
3. Submit. Mojang replies by email when it's approved.

## Part C: Give Nox the client ID

Send me the **Application (client) ID** and I'll put it into Nox (`src-tauri/src/auth.rs`, the `CLIENT_ID` line). It is safe to share: it is public and goes inside the app anyway. **Never** send me your Microsoft password or any "client secret".
