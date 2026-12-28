package com.miletrack.app.domain.model

/**
 * Where the mileage rates come from, and that LocalMiles isn't a government app. Google Play's
 * Misleading Claims policy wants both wherever an app gives government information.
 */
object IrsSource {
    const val RATES_URL = "https://www.irs.gov/tax-professionals/standard-mileage-rates"
    const val DISCLAIMER = "LocalMiles is not a government app. It isn't affiliated with, endorsed by, or " +
        "representing the IRS or any other government agency."
    const val NOT_ADVICE = "Deductions are estimates, not tax advice."

    /** One line for exported reports. */
    const val REPORT_NOTE = "Source of standard mileage rates: $RATES_URL. $DISCLAIMER $NOT_ADVICE"
}
