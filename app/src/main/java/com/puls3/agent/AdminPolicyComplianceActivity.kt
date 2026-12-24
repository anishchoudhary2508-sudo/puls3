package com.puls3.agent

import android.app.Activity
import android.os.Bundle

/**
 * Mandatory Android 12+ policy compliance confirmation screen during QR / Managed Provisioning.
 */
class AdminPolicyComplianceActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_OK)
        finish()
    }
}
