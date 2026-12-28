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

    /** One line for exported reports. The charitable rate is the IRS's even when the business rate is the user's own. */
    fun reportNote(irsBusinessRate: Boolean): String {
        val source = if (irsBusinessRate) {
            "Source of standard mileage rates: $RATES_URL."
        } else {
            "The business rate is the one entered in LocalMiles settings, not an IRS rate. " +
                "Source of the charitable rate: $RATES_URL."
        }
        return "$source $DISCLAIMER $NOT_ADVICE"
    }
}
