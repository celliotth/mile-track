package com.miletrack.app.domain.model

object MileageRates {
    /**
     * IRS standard mileage rate for driving in service of a charitable organization.
     * Fixed by statute (26 U.S.C. § 170(i)), unlike the business rate, so it isn't a user setting.
     */
    const val CHARITABLE_PER_MILE = 0.14
}
