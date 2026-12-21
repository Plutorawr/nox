# Setting up Microsoft sign-in for Nox

Minecraft only lets **approved** launchers sign players in. You do two things once:

1. **Register Nox with Microsoft** (about 10 minutes) to get a *client ID*: a public ID that tells Microsoft "this sign-in is for Nox". It is not a password or secret.
2. **Ask Mojang to approve that client ID** for Minecraft. Approval can take days or weeks, so do this early.

Until Mojang approves, Nox can show the sign-in code and get as far as Xbox, but the last step (Minecraft) will be refused with "not approved yet".

---

## Part A: Register the app (Microsoft Entra / Azure)

1. Open **https://portal.azure.com** and sign in with your Microsoft account.
   - If it says you need a directory, a tenant or an Azure subscription, create the free Azure account it offers. Microsoft may ask for a card to confirm who you are; registering an app is free.
2. In the search bar at the top, type **App registrations** and open it.
3. Click **+ New registration**.
   - **Name:** `Nox`
   - **Supported account types:** choose **Personal Microsoft accounts only**
   - **Redirect URI:** leave empty
   - Click **Register**.
4. You land on the app's **Overview** page. Copy these two values into a note:
   - **Application (client) ID**
   - **Directory (tenant) ID**
5. In the left menu, open **Authentication**. Scroll to **Advanced settings** → **Allow public client flows** → set it to **Yes** → **Save**.
   (Nox signs in with a short code you type on Microsoft's website; this switch allows that.)

## Part B: Ask Mojang for Minecraft access

1. Open **https://aka.ms/mce-reviewappid** (Mojang's "Minecraft API access" form).
2. Fill it in with your details and the two IDs from Part A. If it asks:
   - **App name:** Nox
   - **What it does:** "A minimal desktop launcher for Minecraft: Java Edition. Players sign in with their Microsoft account (device code sign-in) to launch the game with their own profile and skin."
   - **Website:** if you don't have one, ask me and we'll decide what to put.
3. Submit. Mojang replies by email when it's approved.

## Part C: Give Nox the client ID

Send me the **Application (client) ID** and I'll put it into Nox (`src-tauri/src/auth.rs`, the `CLIENT_ID` line). It is safe to share: it is public and goes inside the app anyway. **Never** send me your Microsoft password or any "client secret".
