package com.example.domain.models

enum class ExportScope(val label: String, val shortLabel: String) {
    ALL_LEDGERS("All Ledgers Summary", "All Ledgers"),
    CUSTOMERS("Customer Khata", "Khata"),
    SUPPLIERS("Suppliers", "Suppliers"),
    ALL_BILLS("All Bills (Sales & Purchases)", "Bills"),
    HSN_GST("HSN & GST Summary", "HSN GST")
}

enum class ExportStatusFilter(val label: String) {
    ALL("All"),
    PAID("Paid"),
    PENDING("Pending")
}

enum class ExportFormat(val label: String, val extension: String, val mimeType: String) {
    PDF("PDF Report", "pdf", "application/pdf"),
    CSV("CSV Sheet", "csv", "text/csv")
}

enum class ExportFormatChoice(val label: String) {
    BOTH("PDF + CSV"),
    PDF_ONLY("PDF Only"),
    CSV_ONLY("CSV Only")
}

data class ExportRow(
    val section: String,
    val timestamp: Long,
    val title: String,
    val subtitle: String,
    val totalAmount: Double,
    val paidAmount: Double,
    val pendingAmount: Double,
    val isPaid: Boolean,
    val statusText: String,
    val reference: String = "",
    val hsnCode: String = "",
    val gstRate: Double = 0.0,
    val taxableAmount: Double = 0.0,
    val cgstAmount: Double = 0.0,
    val sgstAmount: Double = 0.0,
    val igstAmount: Double = 0.0,
    val taxAmount: Double = 0.0
)

data class ExportSnapshot(
    val reportTitle: String,
    val subtitle: String,
    val scope: ExportScope,
    val statusFilter: ExportStatusFilter,
    val targetId: String? = null,
    val targetName: String? = null,
    val generatedAt: Long = System.currentTimeMillis(),
    val rows: List<ExportRow>,
    val totalVolume: Double,
    val totalPaid: Double,
    val totalPending: Double,
    val paidCount: Int,
    val pendingCount: Int,
    val totalTaxable: Double = 0.0,
    val totalCgst: Double = 0.0,
    val totalSgst: Double = 0.0,
    val totalIgst: Double = 0.0,
    val totalTax: Double = 0.0
)

data class ExportFileRecord(
    val id: String,
    val fileName: String,
    val title: String,
    val format: ExportFormat,
    val scope: ExportScope,
    val statusFilter: ExportStatusFilter,
    val targetName: String? = null,
    val recordCount: Int,
    val paidTotal: Double,
    val pendingTotal: Double,
    val sizeBytes: Long,
    val createdAt: Long,
    val savedToDownloads: Boolean,
    val filePath: String
)
