/* SPDX-License-Identifier: MIT
 * Copyright (c) 2026 MTR - Multi Trace Route contributors.
 */
package cy.ionescu.mtr.ui

/** A locally saved, self-contained text report. No remote identifier is stored. */
data class SavedReport(
    val id: String,
    val title: String,
    val subtitle: String,
    val report: String,
    val savedAtEpochMs: Long,
)
