# LocalMiles for iPhone: from simulator build to the App Store

Everything here is done in a web browser. GitHub's Mac runners build, sign and upload the app.

## 1. Apple Developer Program

Enroll at https://developer.apple.com/programs/enroll/ as an **Organization**: legal name
`CRC Digital Cooperative LLC`, its D-U-N-S number, website https://crcdigital.me. $99 a year.
Once approved, note the **Team ID** (developer.apple.com > Account > Membership details).

## 2. Agreements for paid apps

App Store Connect > **Business**: accept the Paid Apps agreement and add the bank account and tax
form. In-app purchases don't work, even in TestFlight, until this is active. Also enroll in the
**App Store Small Business Program** (15% fee instead of 30%):
https://developer.apple.com/app-store/small-business-program/

## 3. Register the app

1. https://developer.apple.com/account/resources/identifiers/list > **+** > App IDs > App.
   Description `LocalMiles`, Bundle ID **Explicit** `me.crcdigital.localmiles`. In-App Purchase is
   on by default; nothing else is needed. Continue > Register.
2. https://appstoreconnect.apple.com > Apps > **+** > New App: iOS, Name `LocalMiles` (if taken,
   `LocalMiles: Mileage Log`), English (U.S.), Bundle ID `me.crcdigital.localmiles`, SKU
   `localmiles-ios`, Full Access.
3. The app > **In-App Purchases** > **+**: Non-Consumable, reference name `LocalMiles Pro`,
   Product ID `miletrack_pro` (exactly this; the app looks for it), price $19.99. Display name
   `LocalMiles Pro`, description `Rules, work hours and full reports`. Add a review screenshot of
   the Pro card in Settings. The first in-app purchase is submitted together with the app version.

## 4. Let GitHub sign and upload (one time)

1. App Store Connect > **Users and Access** > **Integrations** > **App Store Connect API** > Team
   Keys > **Generate API Key**. Name `GitHub Actions`, Access **Admin**. Download the `.p8` file
   (Apple allows one download). Note the **Key ID** and **Issuer ID**.
2. GitHub > celliotth/mile-track > Settings > Secrets and variables > Actions > **New repository
   secret**, four times: `APPLE_TEAM_ID`, `ASC_KEY_ID`, `ASC_ISSUER_ID`, and `ASC_KEY_P8` (the whole
   text of the .p8 file, including the BEGIN and END lines).

## 5. TestFlight and the test drive

GitHub > Actions > **iOS TestFlight** > **Run workflow**. The build shows up in App Store Connect >
TestFlight. Add yourself under **Internal Testing** and install it with the TestFlight app.

Before review, on a real iPhone (the simulator can't prove background tracking):

- [ ] Allow location "Always" and motion. Close the app, drive, park. One trip with the right miles
- [ ] A drive with a short stop (gas, red lights) stays one trip
- [ ] A drive after the phone was restarted and the app not opened
- [ ] Settings > Trip detection log looks sane; battery use over a day is acceptable
- [ ] Buy Pro (TestFlight purchases are free), delete the app, reinstall, Restore purchase
- [ ] Backup to iCloud Drive or Google Drive, then restore; restore an Android backup

## 6. Listing

- **Subtitle** (30 max): `Automatic mileage log`
- **Category**: Business; second: Finance. **Age rating**: None to everything.
- **Keywords** (100 max): `mileage,tracker,miles,drive,log,business,volunteer,trip,odometer,car,gig,report,expense,driving,gps`
- **Promotional text**: `Your drives log themselves. No account, no ads, and your trips stay on your phone.`
- **Support URL**: https://crcdigital.me/localmiles/ **Privacy**: https://crcdigital.me/localmiles/privacy/
- **Screenshots**: 6.9" iPhone, from the iOS workflow's demo build (made-up trips only).
- Nothing in the listing, pictures or app may mention the IRS, a tax deduction or an official rate
  (Google rejected the Android app twice over it). Rates are only ever what the user types in.
- **Description**:

> LocalMiles notices when you drive and logs the miles for you. Sort trips as business, personal or
> volunteer with a tap, and have a clean mileage report ready when you need one.
>
> AUTOMATIC: Trips start and end on their own, even when the app is closed. Short stops like gas or a
> red light don't break a drive in two.
>
> PRIVATE: No account, no ads, no tracking. Your trips are stored on your phone. Back them up to a
> folder you choose, such as iCloud Drive.
>
> EASY TO FIX: Join, split, edit or add trips. Delete by mistake? Undo it.
>
> CLEAR TOTALS: Miles by day, week, month, quarter or year, and reports with total miles only
> or with your own rate for each category. LocalMiles doesn't set or suggest rates: check your local
> rules and laws for the rate that applies to you.
>
> LOCALMILES PRO (one-time purchase, no subscription): rules that sort trips by place, work hours,
> and full PDF and spreadsheet reports.
>
> LocalMiles uses location in the background to detect and measure drives. Continued use of GPS
> running in the background can decrease battery life. Dollar amounts are estimates that use the rates you enter.

## 7. App Privacy

"Do you or your third-party partners collect data from this app?" **No**. There is no server and no
third-party SDK. Maps, search and addresses use Apple's own frameworks. Result: **Data Not
Collected**, Tracking: **No**.

## 8. Notes for the reviewer

> No sign-in is needed. LocalMiles uses background location for its main feature: detecting drives and
> measuring their miles while the app is closed. To see it, allow location "Always" and use the
> simulator's Freeway Drive, or drive with the phone. A trip appears in Trips a few minutes after the
> drive ends (Settings > stop time), or right away with End drive. Trips can also be added by hand
> with +. Pro is a one-time in-app purchase in Settings > LocalMiles Pro, with Restore purchase
> beside it. "I need help" opens a text message the person sends themselves; it is not an emergency service.

A short screen recording of a real drive helps here, as it did for Google Play.

Then pick the TestFlight build on the version page > **Add for Review** > **Submit**.
