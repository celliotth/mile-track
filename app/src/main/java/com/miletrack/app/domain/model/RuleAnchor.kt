package com.miletrack.app.domain.model

enum class RuleAnchor {
    START,
    END,
    /** Trips that start OR end at the place (one rule card instead of two). */
    EITHER,
}