package com.roastspend.app.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class DiagnosticStatus(val label: String) {
    WORKING("Ready"),
    PERMISSION_REQUIRED("Allow access"),
    NO_EVENT_RECEIVED("Waiting for an alert"),
    DETAILS_UNAVAILABLE("Alert details hidden"),
    UNSUPPORTED_FORMAT("Could not recognize alert"),
    TRANSACTION_SAVED("Payment added")
}

data class ChannelDiagnostic(
    val eventReceived: Boolean = false,
    val detailsAvailable: Boolean = false,
    val transactionRecognized: Boolean = false,
    val status: DiagnosticStatus = DiagnosticStatus.NO_EVENT_RECEIVED,
    val lastUpdatedMs: Long? = null
)

data class DetectionDiagnosticsState(
    val upi: ChannelDiagnostic = ChannelDiagnostic(),
    val bankSms: ChannelDiagnostic = ChannelDiagnostic()
)

object DetectionDiagnostics {
    private val _state = MutableStateFlow(DetectionDiagnosticsState())
    val state: StateFlow<DetectionDiagnosticsState> = _state.asStateFlow()

    fun reportUpi(
        eventReceived: Boolean,
        detailsAvailable: Boolean,
        transactionRecognized: Boolean,
        status: DiagnosticStatus,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        _state.value = _state.value.copy(
            upi = ChannelDiagnostic(
                eventReceived = eventReceived,
                detailsAvailable = detailsAvailable,
                transactionRecognized = transactionRecognized,
                status = status,
                lastUpdatedMs = timestampMs
            )
        )
    }

    fun reportBankSms(
        eventReceived: Boolean,
        detailsAvailable: Boolean,
        transactionRecognized: Boolean,
        status: DiagnosticStatus,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        _state.value = _state.value.copy(
            bankSms = ChannelDiagnostic(
                eventReceived = eventReceived,
                detailsAvailable = detailsAvailable,
                transactionRecognized = transactionRecognized,
                status = status,
                lastUpdatedMs = timestampMs
            )
        )
    }

    fun reset() {
        _state.value = DetectionDiagnosticsState()
    }
}
