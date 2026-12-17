package com.example.data

import com.example.domain.models.*

/**
 * Provides a cohesive, interconnected set of realistic test data across every module
 * of PharmacyOS (Inventory, Batches, Customers, Customer Payments, Suppliers,
 * Supplier Payments, Sales, Purchases, Returns, Employees, Audit Logs, Settings,
 * and Platform Admin summaries).
 */
object TestDataSeeder {

    private const val HOUR_MS = 60L * 60L * 1000L
    private const val DAY_MS = 24L * HOUR_MS

    data class SeedBundle(
        val storeSettings: StoreSettings,
        val products: List<Product>,
        val batches: List<Batch>,
        val customers: List<Customer>,
        val suppliers: List<Supplier>,
        val sales: List<Sale>,
        val purchases: List<Purchase>,
        val customerPayments: List<CustomerPayment>,
        val supplierPayments: List<SupplierPayment>,
        val salesReturns: List<SalesReturn>,
        val purchaseReturns: List<PurchaseReturn>,
        val memberships: List<Membership>,
        val auditLogs: List<AuditLog>
    )

    fun createSeedBundle(tenantId: String = "demo-tenant"): SeedBundle {
        val now = System.currentTimeMillis()

        val settings = StoreSettings(
            storeName = "PharmacyOS Medicals",
            legalName = "PharmacyOS Healthcare Pvt Ltd",
            phone = "+91 98765 43210",
            email = "store@pharmacyos.com",
            address = "123 Healthcare Avenue, Indiranagar, Bengaluru 560038",
            gstin = "29ABCDE1234F1Z5",
            invoicePrefix = "INV",
            taxRate = 12.0,
            lowStockThreshold = 10
        )

        // 1. Products (14 medications covering In Stock, Low Stock, Out of Stock, multiple categories)
        val products = listOf(
            Product(
                id = "prod-dolo-650",
                name = "Dolo 650mg Tablet",
                code = "MED-101",
                hsnCode = "3004",
                genericName = "Paracetamol 650mg",
                category = "Pain Relief",
                manufacturer = "Micro Labs",
                unit = "Strip of 15",
                purchasePrice = 22.50,
                sellingPrice = 34.00,
                reorderLevel = 20,
                taxRate = 12.0,
                totalStock = 145,
                createdAt = now - 60 * DAY_MS
            ),
            Product(
                id = "prod-aug-625",
                name = "Augmentin 625 Duo",
                code = "MED-102",
                hsnCode = "3004",
                genericName = "Amoxicillin 500mg + Clavulanic Acid 125mg",
                category = "Antibiotics",
                manufacturer = "GSK Pharma",
                unit = "Strip of 10",
                purchasePrice = 148.00,
                sellingPrice = 204.50,
                reorderLevel = 15,
                taxRate = 12.0,
                totalStock = 5, // Low Stock Alert!
                createdAt = now - 58 * DAY_MS
            ),
            Product(
                id = "prod-pan-40",
                name = "Pantocid 40mg Tablet",
                code = "MED-103",
                hsnCode = "3004",
                genericName = "Pantoprazole Sodium 40mg",
                category = "Tablets",
                manufacturer = "Sun Pharma",
                unit = "Strip of 15",
                purchasePrice = 98.00,
                sellingPrice = 158.00,
                reorderLevel = 15,
                taxRate = 12.0,
                totalStock = 85,
                createdAt = now - 55 * DAY_MS
            ),
            Product(
                id = "prod-azi-500",
                name = "Azithral 500mg Tablet",
                code = "MED-104",
                hsnCode = "3004",
                genericName = "Azithromycin 500mg",
                category = "Antibiotics",
                manufacturer = "Alembic Pharma",
                unit = "Strip of 5",
                purchasePrice = 82.00,
                sellingPrice = 131.00,
                reorderLevel = 12,
                taxRate = 12.0,
                totalStock = 4, // Low Stock Alert!
                createdAt = now - 52 * DAY_MS
            ),
            Product(
                id = "prod-glyco-gp2",
                name = "Glycomet-GP 2 Tablet",
                code = "MED-105",
                hsnCode = "3004",
                genericName = "Glimepiride 2mg + Metformin 500mg",
                category = "Diabetes",
                manufacturer = "USV Ltd",
                unit = "Strip of 15",
                purchasePrice = 104.00,
                sellingPrice = 162.00,
                reorderLevel = 15,
                taxRate = 12.0,
                totalStock = 72,
                createdAt = now - 50 * DAY_MS
            ),
            Product(
                id = "prod-benadryl-100",
                name = "Benadryl Cough Formula 100ml",
                code = "MED-106",
                hsnCode = "3004",
                genericName = "Diphenhydramine + Ammonium Chloride",
                category = "Syrups",
                manufacturer = "Johnson & Johnson",
                unit = "Bottle 100ml",
                purchasePrice = 78.00,
                sellingPrice = 126.00,
                reorderLevel = 10,
                taxRate = 12.0,
                totalStock = 0, // Out of Stock Critical Alert!
                createdAt = now - 48 * DAY_MS
            ),
            Product(
                id = "prod-atorva-20",
                name = "Atorva 20mg Tablet",
                code = "MED-107",
                hsnCode = "3004",
                genericName = "Atorvastatin 20mg",
                category = "Cardiac",
                manufacturer = "Zydus Healthcare",
                unit = "Strip of 15",
                purchasePrice = 122.00,
                sellingPrice = 198.00,
                reorderLevel = 12,
                taxRate = 12.0,
                totalStock = 6, // Low Stock Alert!
                createdAt = now - 46 * DAY_MS
            ),
            Product(
                id = "prod-volini-30",
                name = "Volini Pain Relief Gel 30g",
                code = "MED-108",
                hsnCode = "3004",
                genericName = "Diclofenac Diethylamine + Linseed Oil",
                category = "Ointments",
                manufacturer = "Sun Pharma",
                unit = "Tube 30g",
                purchasePrice = 74.00,
                sellingPrice = 115.00,
                reorderLevel = 10,
                taxRate = 12.0,
                totalStock = 38,
                createdAt = now - 44 * DAY_MS
            ),
            Product(
                id = "prod-telma-40",
                name = "Telma 40mg Tablet",
                code = "MED-109",
                hsnCode = "3004",
                genericName = "Telmisartan 40mg",
                category = "Cardiac",
                manufacturer = "Glenmark Pharma",
                unit = "Strip of 30",
                purchasePrice = 165.00,
                sellingPrice = 248.00,
                reorderLevel = 15,
                taxRate = 12.0,
                totalStock = 64,
                createdAt = now - 42 * DAY_MS
            ),
            Product(
                id = "prod-omez-20",
                name = "Omez 20mg Capsule",
                code = "MED-110",
                hsnCode = "3004",
                genericName = "Omeprazole 20mg",
                category = "Capsules",
                manufacturer = "Dr. Reddy's",
                unit = "Strip of 20",
                purchasePrice = 42.00,
                sellingPrice = 68.00,
                reorderLevel = 20,
                taxRate = 12.0,
                totalStock = 110,
                createdAt = now - 40 * DAY_MS
            ),
            Product(
                id = "prod-shelcal-500",
                name = "Shelcal 500mg Tablet",
                code = "MED-111",
                hsnCode = "2106",
                genericName = "Elemental Calcium 500mg + Vitamin D3",
                category = "Vitamins",
                manufacturer = "Torrent Pharma",
                unit = "Strip of 15",
                purchasePrice = 86.00,
                sellingPrice = 136.00,
                reorderLevel = 15,
                taxRate = 18.0,
                totalStock = 92,
                createdAt = now - 38 * DAY_MS
            ),
            Product(
                id = "prod-allegra-120",
                name = "Allegra 120mg Tablet",
                code = "MED-112",
                hsnCode = "3004",
                genericName = "Fexofenadine 120mg",
                category = "Tablets",
                manufacturer = "Sanofi India",
                unit = "Strip of 10",
                purchasePrice = 138.00,
                sellingPrice = 212.00,
                reorderLevel = 10,
                taxRate = 12.0,
                totalStock = 52,
                createdAt = now - 35 * DAY_MS
            ),
            Product(
                id = "prod-lantus-pen",
                name = "Lantus SoloStar Insulin Pen",
                code = "MED-113",
                hsnCode = "3004",
                genericName = "Insulin Glargine 100 IU/ml",
                category = "Injections",
                manufacturer = "Sanofi India",
                unit = "Pen 3ml",
                purchasePrice = 460.00,
                sellingPrice = 625.00,
                reorderLevel = 8,
                taxRate = 5.0,
                totalStock = 24,
                createdAt = now - 30 * DAY_MS
            ),
            Product(
                id = "prod-cetirizine-10",
                name = "Okacet 10mg Tablet",
                code = "MED-114",
                hsnCode = "3004",
                genericName = "Cetirizine Hydrochloride 10mg",
                category = "Tablets",
                manufacturer = "Cipla Ltd",
                unit = "Strip of 10",
                purchasePrice = 11.00,
                sellingPrice = 21.00,
                reorderLevel = 25,
                taxRate = 12.0,
                totalStock = 160,
                createdAt = now - 28 * DAY_MS
            )
        )

        // 2. Batches (including multi-batch products, near-expiry batches, and an expired batch for reports)
        val batches = listOf(
            Batch(
                id = "bat-dolo-1",
                productId = "prod-dolo-650",
                batchNumber = "DL2601A",
                expiryDate = now + 240 * DAY_MS,
                purchasePrice = 22.50,
                sellingPrice = 34.00,
                quantity = 95,
                updatedAt = now - 5 * DAY_MS
            ),
            Batch(
                id = "bat-dolo-2",
                productId = "prod-dolo-650",
                batchNumber = "DL2512B",
                expiryDate = now + 22 * DAY_MS, // Near expiry!
                purchasePrice = 21.80,
                sellingPrice = 34.00,
                quantity = 50,
                updatedAt = now - 12 * DAY_MS
            ),
            Batch(
                id = "bat-aug-1",
                productId = "prod-aug-625",
                batchNumber = "AG2604X",
                expiryDate = now + 185 * DAY_MS,
                purchasePrice = 148.00,
                sellingPrice = 204.50,
                quantity = 5,
                updatedAt = now - 2 * DAY_MS
            ),
            Batch(
                id = "bat-pan-1",
                productId = "prod-pan-40",
                batchNumber = "PN2607K",
                expiryDate = now + 310 * DAY_MS,
                purchasePrice = 98.00,
                sellingPrice = 158.00,
                quantity = 65,
                updatedAt = now - 4 * DAY_MS
            ),
            Batch(
                id = "bat-pan-2",
                productId = "prod-pan-40",
                batchNumber = "PN2510C",
                expiryDate = now + 16 * DAY_MS, // Near expiry!
                purchasePrice = 95.00,
                sellingPrice = 158.00,
                quantity = 20,
                updatedAt = now - 18 * DAY_MS
            ),
            Batch(
                id = "bat-azi-1",
                productId = "prod-azi-500",
                batchNumber = "AZ2602M",
                expiryDate = now + 150 * DAY_MS,
                purchasePrice = 82.00,
                sellingPrice = 131.00,
                quantity = 4,
                updatedAt = now - 1 * DAY_MS
            ),
            Batch(
                id = "bat-glyco-1",
                productId = "prod-glyco-gp2",
                batchNumber = "GL2608P",
                expiryDate = now + 410 * DAY_MS,
                purchasePrice = 104.00,
                sellingPrice = 162.00,
                quantity = 72,
                updatedAt = now - 7 * DAY_MS
            ),
            Batch(
                id = "bat-benadryl-1",
                productId = "prod-benadryl-100",
                batchNumber = "BN2509R",
                expiryDate = now + 90 * DAY_MS,
                purchasePrice = 78.00,
                sellingPrice = 126.00,
                quantity = 0, // Out of stock
                updatedAt = now - 3 * DAY_MS
            ),
            Batch(
                id = "bat-atorva-1",
                productId = "prod-atorva-20",
                batchNumber = "AT2603T",
                expiryDate = now + 220 * DAY_MS,
                purchasePrice = 122.00,
                sellingPrice = 198.00,
                quantity = 6,
                updatedAt = now - 2 * DAY_MS
            ),
            Batch(
                id = "bat-volini-1",
                productId = "prod-volini-30",
                batchNumber = "VL2605E",
                expiryDate = now + 275 * DAY_MS,
                purchasePrice = 74.00,
                sellingPrice = 115.00,
                quantity = 30,
                updatedAt = now - 6 * DAY_MS
            ),
            Batch(
                id = "bat-volini-exp",
                productId = "prod-volini-30",
                batchNumber = "VL2401OLD",
                expiryDate = now - 12 * DAY_MS, // Expired batch in store!
                purchasePrice = 70.00,
                sellingPrice = 110.00,
                quantity = 8,
                updatedAt = now - 40 * DAY_MS
            ),
            Batch(
                id = "bat-telma-1",
                productId = "prod-telma-40",
                batchNumber = "TL2611N",
                expiryDate = now + 380 * DAY_MS,
                purchasePrice = 165.00,
                sellingPrice = 248.00,
                quantity = 64,
                updatedAt = now - 5 * DAY_MS
            ),
            Batch(
                id = "bat-omez-1",
                productId = "prod-omez-20",
                batchNumber = "OM2609H",
                expiryDate = now + 320 * DAY_MS,
                purchasePrice = 42.00,
                sellingPrice = 68.00,
                quantity = 110,
                updatedAt = now - 8 * DAY_MS
            ),
            Batch(
                id = "bat-shelcal-1",
                productId = "prod-shelcal-500",
                batchNumber = "SH2606W",
                expiryDate = now + 290 * DAY_MS,
                purchasePrice = 86.00,
                sellingPrice = 136.00,
                quantity = 92,
                updatedAt = now - 9 * DAY_MS
            ),
            Batch(
                id = "bat-allegra-1",
                productId = "prod-allegra-120",
                batchNumber = "AL2601D",
                expiryDate = now + 26 * DAY_MS, // Near expiry!
                purchasePrice = 138.00,
                sellingPrice = 212.00,
                quantity = 12,
                updatedAt = now - 14 * DAY_MS
            ),
            Batch(
                id = "bat-allegra-2",
                productId = "prod-allegra-120",
                batchNumber = "AL2610F",
                expiryDate = now + 365 * DAY_MS,
                purchasePrice = 138.00,
                sellingPrice = 212.00,
                quantity = 40,
                updatedAt = now - 3 * DAY_MS
            ),
            Batch(
                id = "bat-lantus-1",
                productId = "prod-lantus-pen",
                batchNumber = "LN2604Z",
                expiryDate = now + 210 * DAY_MS,
                purchasePrice = 460.00,
                sellingPrice = 625.00,
                quantity = 24,
                updatedAt = now - 4 * DAY_MS
            ),
            Batch(
                id = "bat-cet-1",
                productId = "prod-cetirizine-10",
                batchNumber = "OK2612Q",
                expiryDate = now + 450 * DAY_MS,
                purchasePrice = 11.00,
                sellingPrice = 21.00,
                quantity = 160,
                updatedAt = now - 10 * DAY_MS
            )
        )

        // 3. Customers (Khata accounts with realistic balances)
        val customers = listOf(
            Customer(
                id = "cust-01",
                name = "Rajesh Sharma",
                phone = "+91 98450 11223",
                email = "rajesh.sharma@example.com",
                address = "42, 12th Main, Indiranagar, Bengaluru",
                balance = 1450.00,
                createdAt = now - 45 * DAY_MS
            ),
            Customer(
                id = "cust-02",
                name = "Priya Verma",
                phone = "+91 98801 44556",
                email = "priya.verma@example.com",
                address = "18, HAL 2nd Stage, Bengaluru",
                balance = 680.00,
                createdAt = now - 40 * DAY_MS
            ),
            Customer(
                id = "cust-03",
                name = "Dr. Anil Mehta",
                phone = "+91 99001 77889",
                email = "dr.anil.mehta@clinic.in",
                address = "Mehta Polyclinic, CMH Road, Bengaluru",
                balance = 3240.00,
                createdAt = now - 38 * DAY_MS
            ),
            Customer(
                id = "cust-04",
                name = "Sunita Devi",
                phone = "+91 97402 33445",
                email = "sunita.devi@example.com",
                address = "7B, Domlur Layout, Bengaluru",
                balance = 0.00,
                createdAt = now - 32 * DAY_MS
            ),
            Customer(
                id = "cust-05",
                name = "Vikram Malhotra",
                phone = "+91 96112 55667",
                email = "vikram.m@example.com",
                address = "105, Koramangala 4th Block, Bengaluru",
                balance = 920.00,
                createdAt = now - 25 * DAY_MS
            ),
            Customer(
                id = "cust-06",
                name = "Meena Kumari",
                phone = "+91 94480 88990",
                email = "meena.k@example.com",
                address = "29, Ulsoor Lake Road, Bengaluru",
                balance = 415.00,
                createdAt = now - 20 * DAY_MS
            ),
            Customer(
                id = "cust-07",
                name = "Ramesh Gupta",
                phone = "+91 98451 66778",
                email = "ramesh.gupta@example.com",
                address = "88, Jeevan Bima Nagar, Bengaluru",
                balance = 0.00,
                createdAt = now - 16 * DAY_MS
            ),
            Customer(
                id = "cust-08",
                name = "Kavita Nair",
                phone = "+91 99805 22334",
                email = "kavita.nair@example.com",
                address = "14, Defence Colony, Indiranagar",
                balance = 2150.00,
                createdAt = now - 12 * DAY_MS
            )
        )

        // 4. Suppliers / Distributors
        val suppliers = listOf(
            Supplier(
                id = "supp-01",
                name = "MedPlus Pharma Distributors",
                phone = "+91 80 4112 9001",
                email = "orders@medplusdist.in",
                address = "Sultanpet Pharma Market, Bengaluru",
                gstin = "29AABCM4412K1Z3",
                balance = 18500.00,
                createdAt = now - 90 * DAY_MS
            ),
            Supplier(
                id = "supp-02",
                name = "Apollo Wholesale Healthcare",
                phone = "+91 80 4221 8840",
                email = "supply@apollowholesale.in",
                address = "Peenya Industrial Area, Bengaluru",
                gstin = "29AAACA8821D1Z8",
                balance = 12400.00,
                createdAt = now - 85 * DAY_MS
            ),
            Supplier(
                id = "supp-03",
                name = "Sunrise Lifesciences Agencies",
                phone = "+91 80 2667 3312",
                email = "billing@sunriselife.in",
                address = "Jayanagar 4th Block, Bengaluru",
                gstin = "29AABCS9102R1Z1",
                balance = 0.00,
                createdAt = now - 75 * DAY_MS
            ),
            Supplier(
                id = "supp-04",
                name = "Cipla Direct Stockist Hub",
                phone = "+91 80 4098 5520",
                email = "stockist.blr@cipla-hub.in",
                address = "Yeshwanthpur Logistics Park, Bengaluru",
                gstin = "29AAACC1204E1Z5",
                balance = 24750.00,
                createdAt = now - 70 * DAY_MS
            ),
            Supplier(
                id = "supp-05",
                name = "Mahaveer Surgical & Pharma",
                phone = "+91 80 2223 7741",
                email = "sales@mahaveerpharma.in",
                address = "Chickpet Main Road, Bengaluru",
                gstin = "29AABFM7710H1Z9",
                balance = 6800.00,
                createdAt = now - 60 * DAY_MS
            ),
            Supplier(
                id = "supp-06",
                name = "Bharat Medical Agencies",
                phone = "+91 80 2334 1190",
                email = "dispatch@bharatmed.in",
                address = "Rajajinagar 2nd Stage, Bengaluru",
                gstin = "29AABCB3321P1Z2",
                balance = 9300.00,
                createdAt = now - 50 * DAY_MS
            )
        )

        // 5. Sales Invoices (Today, This Month, and Older for Reports timeframe switching)
        val sales = listOf(
            Sale(
                id = "sale-01",
                invoiceNumber = "INV-2026-1042",
                customerId = "cust-01",
                customerName = "Rajesh Sharma",
                totalAmount = 842.00,
                amountPaid = 500.00,
                paymentMethod = "UPI",
                status = "COMPLETED",
                timestamp = now - 25 * 60L * 1000L, // 25 mins ago (Today)
                createdBy = "admin@pharmacyos.com"
            ),
            Sale(
                id = "sale-02",
                invoiceNumber = "INV-2026-1041",
                customerId = "",
                customerName = "Walk-in Customer",
                totalAmount = 468.50,
                amountPaid = 468.50,
                paymentMethod = "Cash",
                status = "COMPLETED",
                timestamp = now - 1 * HOUR_MS, // Today
                createdBy = "sneha.staff@pharmacyos.com"
            ),
            Sale(
                id = "sale-03",
                invoiceNumber = "INV-2026-1040",
                customerId = "cust-03",
                customerName = "Dr. Anil Mehta",
                totalAmount = 2490.00,
                amountPaid = 1200.00,
                paymentMethod = "Dues",
                status = "COMPLETED",
                timestamp = now - 2 * HOUR_MS, // Today
                createdBy = "admin@pharmacyos.com"
            ),
            Sale(
                id = "sale-04",
                invoiceNumber = "INV-2026-1039",
                customerId = "cust-04",
                customerName = "Sunita Devi",
                totalAmount = 625.00,
                amountPaid = 625.00,
                paymentMethod = "Card",
                status = "COMPLETED",
                timestamp = now - 3 * HOUR_MS, // Today
                createdBy = "rohit.mgr@pharmacyos.com"
            ),
            Sale(
                id = "sale-05",
                invoiceNumber = "INV-2026-1038",
                customerId = "cust-08",
                customerName = "Kavita Nair",
                totalAmount = 1350.00,
                amountPaid = 600.00,
                paymentMethod = "UPI",
                status = "COMPLETED",
                timestamp = now - 4 * HOUR_MS, // Today
                createdBy = "sneha.staff@pharmacyos.com"
            ),
            Sale(
                id = "sale-06",
                invoiceNumber = "INV-2026-1037",
                customerId = "cust-02",
                customerName = "Priya Verma",
                totalAmount = 1180.00,
                amountPaid = 500.00,
                paymentMethod = "Dues",
                status = "COMPLETED",
                timestamp = now - 2 * DAY_MS, // This month
                createdBy = "admin@pharmacyos.com"
            ),
            Sale(
                id = "sale-07",
                invoiceNumber = "INV-2026-1036",
                customerId = "cust-05",
                customerName = "Vikram Malhotra",
                totalAmount = 1920.00,
                amountPaid = 1000.00,
                paymentMethod = "Card",
                status = "COMPLETED",
                timestamp = now - 5 * DAY_MS, // This month
                createdBy = "rohit.mgr@pharmacyos.com"
            ),
            Sale(
                id = "sale-08",
                invoiceNumber = "INV-2026-1035",
                customerId = "cust-07",
                customerName = "Ramesh Gupta",
                totalAmount = 740.00,
                amountPaid = 740.00,
                paymentMethod = "Cash",
                status = "COMPLETED",
                timestamp = now - 8 * DAY_MS, // This month
                createdBy = "sneha.staff@pharmacyos.com"
            ),
            Sale(
                id = "sale-09",
                invoiceNumber = "INV-2026-1029",
                customerId = "cust-06",
                customerName = "Meena Kumari",
                totalAmount = 915.00,
                amountPaid = 500.00,
                paymentMethod = "UPI",
                status = "COMPLETED",
                timestamp = now - 36 * DAY_MS, // Previous month (All Time)
                createdBy = "admin@pharmacyos.com"
            ),
            Sale(
                id = "sale-10",
                invoiceNumber = "INV-2026-1024",
                customerId = "cust-03",
                customerName = "Dr. Anil Mehta",
                totalAmount = 4250.00,
                amountPaid = 4250.00,
                paymentMethod = "Card",
                status = "COMPLETED",
                timestamp = now - 44 * DAY_MS, // Previous month (All Time)
                createdBy = "admin@pharmacyos.com"
            )
        )

        // 6. Inward Purchases
        val purchases = listOf(
            Purchase(
                id = "pur-01",
                invoiceNumber = "SUP-MP-8841",
                supplierId = "supp-01",
                supplierName = "MedPlus Pharma Distributors",
                purchaseDate = now - 3 * HOUR_MS,
                totalAmount = 28500.00,
                amountPaid = 10000.00,
                outstanding = 18500.00,
                paymentStatus = "PARTIAL",
                paymentMethod = "Bank Transfer",
                timestamp = now - 3 * HOUR_MS,
                createdBy = "admin@pharmacyos.com"
            ),
            Purchase(
                id = "pur-02",
                invoiceNumber = "SUP-AP-7720",
                supplierId = "supp-02",
                supplierName = "Apollo Wholesale Healthcare",
                purchaseDate = now - 2 * DAY_MS,
                totalAmount = 22400.00,
                amountPaid = 10000.00,
                outstanding = 12400.00,
                paymentStatus = "PARTIAL",
                paymentMethod = "UPI",
                timestamp = now - 2 * DAY_MS,
                createdBy = "rohit.mgr@pharmacyos.com"
            ),
            Purchase(
                id = "pur-03",
                invoiceNumber = "SUP-SL-5519",
                supplierId = "supp-03",
                supplierName = "Sunrise Lifesciences Agencies",
                purchaseDate = now - 4 * DAY_MS,
                totalAmount = 14800.00,
                amountPaid = 14800.00,
                outstanding = 0.00,
                paymentStatus = "PAID",
                paymentMethod = "Bank Transfer",
                timestamp = now - 4 * DAY_MS,
                createdBy = "admin@pharmacyos.com"
            ),
            Purchase(
                id = "pur-04",
                invoiceNumber = "SUP-CP-9012",
                supplierId = "supp-04",
                supplierName = "Cipla Direct Stockist Hub",
                purchaseDate = now - 7 * DAY_MS,
                totalAmount = 24750.00,
                amountPaid = 0.00,
                outstanding = 24750.00,
                paymentStatus = "UNPAID",
                paymentMethod = "Cheque",
                timestamp = now - 7 * DAY_MS,
                createdBy = "admin@pharmacyos.com"
            ),
            Purchase(
                id = "pur-05",
                invoiceNumber = "SUP-MV-3318",
                supplierId = "supp-05",
                supplierName = "Mahaveer Surgical & Pharma",
                purchaseDate = now - 11 * DAY_MS,
                totalAmount = 11800.00,
                amountPaid = 5000.00,
                outstanding = 6800.00,
                paymentStatus = "PARTIAL",
                paymentMethod = "Bank Transfer",
                timestamp = now - 11 * DAY_MS,
                createdBy = "rohit.mgr@pharmacyos.com"
            ),
            Purchase(
                id = "pur-06",
                invoiceNumber = "SUP-BM-4490",
                supplierId = "supp-06",
                supplierName = "Bharat Medical Agencies",
                purchaseDate = now - 38 * DAY_MS,
                totalAmount = 19300.00,
                amountPaid = 10000.00,
                outstanding = 9300.00,
                paymentStatus = "PARTIAL",
                paymentMethod = "Bank Transfer",
                timestamp = now - 38 * DAY_MS,
                createdBy = "admin@pharmacyos.com"
            )
        )

        // 7. Customer Payments (Khata collections)
        val customerPayments = listOf(
            CustomerPayment(
                id = "cpay-01",
                customerId = "cust-01",
                customerName = "Rajesh Sharma",
                amount = 800.00,
                paymentMethod = "UPI",
                reference = "UPI/6123984510",
                timestamp = now - 1 * HOUR_MS,
                createdBy = "admin@pharmacyos.com"
            ),
            CustomerPayment(
                id = "cpay-02",
                customerId = "cust-03",
                customerName = "Dr. Anil Mehta",
                amount = 2500.00,
                paymentMethod = "Card",
                reference = "POS-99412",
                timestamp = now - 1 * DAY_MS,
                createdBy = "rohit.mgr@pharmacyos.com"
            ),
            CustomerPayment(
                id = "cpay-03",
                customerId = "cust-04",
                customerName = "Sunita Devi",
                amount = 450.00,
                paymentMethod = "Cash",
                reference = "CASH-RECEIPT-81",
                timestamp = now - 3 * DAY_MS,
                createdBy = "sneha.staff@pharmacyos.com"
            ),
            CustomerPayment(
                id = "cpay-04",
                customerId = "cust-05",
                customerName = "Vikram Malhotra",
                amount = 1100.00,
                paymentMethod = "UPI",
                reference = "UPI/6118002314",
                timestamp = now - 6 * DAY_MS,
                createdBy = "admin@pharmacyos.com"
            ),
            CustomerPayment(
                id = "cpay-05",
                customerId = "cust-08",
                customerName = "Kavita Nair",
                amount = 950.00,
                paymentMethod = "Cash",
                reference = "CASH-RECEIPT-74",
                timestamp = now - 10 * DAY_MS,
                createdBy = "rohit.mgr@pharmacyos.com"
            )
        )

        // 8. Supplier Payments (Distributor settlements)
        val supplierPayments = listOf(
            SupplierPayment(
                id = "spay-01",
                supplierId = "supp-01",
                supplierName = "MedPlus Pharma Distributors",
                purchaseId = "pur-01",
                amount = 10000.00,
                paymentMethod = "Bank Transfer",
                reference = "NEFT2612098412",
                timestamp = now - 2 * HOUR_MS,
                createdBy = "admin@pharmacyos.com"
            ),
            SupplierPayment(
                id = "spay-02",
                supplierId = "supp-02",
                supplierName = "Apollo Wholesale Healthcare",
                purchaseId = "pur-02",
                amount = 10000.00,
                paymentMethod = "UPI",
                reference = "UPI/9988123401",
                timestamp = now - 2 * DAY_MS,
                createdBy = "rohit.mgr@pharmacyos.com"
            ),
            SupplierPayment(
                id = "spay-03",
                supplierId = "supp-03",
                supplierName = "Sunrise Lifesciences Agencies",
                purchaseId = "pur-03",
                amount = 14800.00,
                paymentMethod = "Bank Transfer",
                reference = "RTGS2612041190",
                timestamp = now - 4 * DAY_MS,
                createdBy = "admin@pharmacyos.com"
            ),
            SupplierPayment(
                id = "spay-04",
                supplierId = "supp-05",
                supplierName = "Mahaveer Surgical & Pharma",
                purchaseId = "pur-05",
                amount = 5000.00,
                paymentMethod = "Cheque",
                reference = "CHQ-441092",
                timestamp = now - 9 * DAY_MS,
                createdBy = "admin@pharmacyos.com"
            )
        )

        // 9. Sales Returns
        val salesReturns = listOf(
            SalesReturn(
                id = "sret-01",
                saleId = "sale-02",
                invoiceNumber = "INV-2026-1041",
                customerId = "",
                totalRefund = 204.50,
                reason = "Doctor revised antibiotic prescription",
                timestamp = now - 45 * 60L * 1000L,
                createdBy = "sneha.staff@pharmacyos.com"
            ),
            SalesReturn(
                id = "sret-02",
                saleId = "sale-06",
                invoiceNumber = "INV-2026-1037",
                customerId = "cust-02",
                totalRefund = 158.00,
                reason = "Damaged blister strip noticed at counter",
                timestamp = now - 1 * DAY_MS,
                createdBy = "rohit.mgr@pharmacyos.com"
            ),
            SalesReturn(
                id = "sret-03",
                saleId = "sale-07",
                invoiceNumber = "INV-2026-1036",
                customerId = "cust-05",
                totalRefund = 248.00,
                reason = "Duplicate strip purchased by family member",
                timestamp = now - 4 * DAY_MS,
                createdBy = "admin@pharmacyos.com"
            ),
            SalesReturn(
                id = "sret-04",
                saleId = "sale-08",
                invoiceNumber = "INV-2026-1035",
                customerId = "cust-07",
                totalRefund = 136.00,
                reason = "Wrong dosage strength requested",
                timestamp = now - 7 * DAY_MS,
                createdBy = "sneha.staff@pharmacyos.com"
            )
        )

        // 10. Purchase Returns
        val purchaseReturns = listOf(
            PurchaseReturn(
                id = "pret-01",
                purchaseId = "pur-01",
                supplierId = "supp-01",
                totalAmount = 1480.00,
                reason = "Near-expiry strips returned for credit note",
                timestamp = now - 1 * DAY_MS,
                createdBy = "admin@pharmacyos.com"
            ),
            PurchaseReturn(
                id = "pret-02",
                purchaseId = "pur-02",
                supplierId = "supp-02",
                totalAmount = 936.00,
                reason = "Transit leakage on Benadryl carton",
                timestamp = now - 3 * DAY_MS,
                createdBy = "rohit.mgr@pharmacyos.com"
            ),
            PurchaseReturn(
                id = "pret-03",
                purchaseId = "pur-05",
                supplierId = "supp-05",
                totalAmount = 560.00,
                reason = "Expired Volini batch VL2401OLD claim raised",
                timestamp = now - 8 * DAY_MS,
                createdBy = "admin@pharmacyos.com"
            )
        )

        // 11. Staff / Memberships
        val memberships = listOf(
            Membership(
                uid = "emp-owner-01",
                email = "admin@pharmacyos.com",
                name = "Navneet Soni",
                role = "OWNER",
                status = "ACTIVE",
                tenantId = tenantId,
                joinedAt = now - 120 * DAY_MS
            ),
            Membership(
                uid = "emp-mgr-02",
                email = "rohit.mgr@pharmacyos.com",
                name = "Rohit Deshmukh",
                role = "MANAGER",
                status = "ACTIVE",
                tenantId = tenantId,
                joinedAt = now - 90 * DAY_MS
            ),
            Membership(
                uid = "emp-staff-03",
                email = "sneha.staff@pharmacyos.com",
                name = "Sneha Kulkarni",
                role = "STAFF",
                status = "ACTIVE",
                tenantId = tenantId,
                joinedAt = now - 65 * DAY_MS
            ),
            Membership(
                uid = "emp-staff-04",
                email = "arjun.pos@pharmacyos.com",
                name = "Arjun Rao",
                role = "STAFF",
                status = "ACTIVE",
                tenantId = tenantId,
                joinedAt = now - 40 * DAY_MS
            ),
            Membership(
                uid = "emp-staff-05",
                email = "pooja.intern@pharmacyos.com",
                name = "Pooja Iyer",
                role = "STAFF",
                status = "INACTIVE",
                tenantId = tenantId,
                joinedAt = now - 25 * DAY_MS
            )
        )

        // 12. Audit Logs
        val auditLogs = listOf(
            AuditLog(
                id = "log-01",
                action = "CREATE_SALE",
                actorUid = "emp-owner-01",
                actorEmail = "admin@pharmacyos.com",
                targetTenant = tenantId,
                referenceId = "sale-01",
                details = "Generated POS invoice INV-2026-1042 for Rajesh Sharma (₹842.00)",
                timestamp = now - 25 * 60L * 1000L
            ),
            AuditLog(
                id = "log-02",
                action = "LOW_STOCK_ALERT",
                actorUid = "system",
                actorEmail = "system@pharmacyos.com",
                targetTenant = tenantId,
                referenceId = "prod-aug-625",
                details = "Augmentin 625 Duo fell to 5 units (threshold: 15)",
                timestamp = now - 40 * 60L * 1000L
            ),
            AuditLog(
                id = "log-03",
                action = "CUSTOMER_PAYMENT",
                actorUid = "emp-owner-01",
                actorEmail = "admin@pharmacyos.com",
                targetTenant = tenantId,
                referenceId = "cpay-01",
                details = "Collected ₹800.00 via UPI from Rajesh Sharma",
                timestamp = now - 1 * HOUR_MS
            ),
            AuditLog(
                id = "log-04",
                action = "SUPPLIER_PAYMENT",
                actorUid = "emp-owner-01",
                actorEmail = "admin@pharmacyos.com",
                targetTenant = tenantId,
                referenceId = "spay-01",
                details = "Paid ₹10,000.00 to MedPlus Pharma Distributors (NEFT2612098412)",
                timestamp = now - 2 * HOUR_MS
            ),
            AuditLog(
                id = "log-05",
                action = "CREATE_PURCHASE",
                actorUid = "emp-owner-01",
                actorEmail = "admin@pharmacyos.com",
                targetTenant = tenantId,
                referenceId = "pur-01",
                details = "Recorded inward stock bill SUP-MP-8841 from MedPlus Pharma (₹28,500.00)",
                timestamp = now - 3 * HOUR_MS
            ),
            AuditLog(
                id = "log-06",
                action = "SALES_RETURN",
                actorUid = "emp-staff-03",
                actorEmail = "sneha.staff@pharmacyos.com",
                targetTenant = tenantId,
                referenceId = "sret-01",
                details = "Processed customer return on INV-2026-1041 (₹204.50 refunded)",
                timestamp = now - 5 * HOUR_MS
            ),
            AuditLog(
                id = "log-07",
                action = "STOCK_ADJUSTMENT",
                actorUid = "emp-mgr-02",
                actorEmail = "rohit.mgr@pharmacyos.com",
                targetTenant = tenantId,
                referenceId = "bat-volini-exp",
                details = "Flagged 8 expired tubes in batch VL2401OLD for distributor return",
                timestamp = now - 1 * DAY_MS
            ),
            AuditLog(
                id = "log-08",
                action = "ADD_EMPLOYEE",
                actorUid = "emp-owner-01",
                actorEmail = "admin@pharmacyos.com",
                targetTenant = tenantId,
                referenceId = "emp-staff-04",
                details = "Added Arjun Rao (arjun.pos@pharmacyos.com) with STAFF role",
                timestamp = now - 3 * DAY_MS
            ),
            AuditLog(
                id = "log-09",
                action = "UPDATE_SETTINGS",
                actorUid = "emp-owner-01",
                actorEmail = "admin@pharmacyos.com",
                targetTenant = tenantId,
                referenceId = "store",
                details = "Updated low stock threshold to 10 units and default GST to 12%",
                timestamp = now - 5 * DAY_MS
            ),
            AuditLog(
                id = "log-10",
                action = "PURCHASE_RETURN",
                actorUid = "emp-mgr-02",
                actorEmail = "rohit.mgr@pharmacyos.com",
                targetTenant = tenantId,
                referenceId = "pret-02",
                details = "Returned damaged syrup carton to Apollo Wholesale (₹936.00)",
                timestamp = now - 6 * DAY_MS
            )
        )

        return SeedBundle(
            storeSettings = settings,
            products = products,
            batches = batches,
            customers = customers,
            suppliers = suppliers,
            sales = sales,
            purchases = purchases,
            customerPayments = customerPayments,
            supplierPayments = supplierPayments,
            salesReturns = salesReturns,
            purchaseReturns = purchaseReturns,
            memberships = memberships,
            auditLogs = auditLogs
        )
    }

    fun createSampleAdminPharmacies(): List<AdminPharmacySummary> {
        val now = System.currentTimeMillis()
        return listOf(
            AdminPharmacySummary(
                tenantId = "demo-tenant",
                name = "PharmacyOS Medicals",
                ownerEmail = "admin@pharmacyos.com",
                status = "ACTIVE",
                userCount = 5,
                salesCount = 142,
                purchasesCount = 28,
                productsCount = 14,
                createdAt = now - 120 * DAY_MS
            ),
            AdminPharmacySummary(
                tenantId = "tenant-wellness-blr",
                name = "Wellness Care Pharmacy",
                ownerEmail = "dr.kapoor@wellnesscare.in",
                status = "ACTIVE",
                userCount = 8,
                salesCount = 315,
                purchasesCount = 54,
                productsCount = 420,
                createdAt = now - 95 * DAY_MS
            ),
            AdminPharmacySummary(
                tenantId = "tenant-apollo-koramangala",
                name = "CityLife Medico & Surgicals",
                ownerEmail = "ops@citylifemedico.in",
                status = "ACTIVE",
                userCount = 4,
                salesCount = 198,
                purchasesCount = 33,
                productsCount = 290,
                createdAt = now - 72 * DAY_MS
            ),
            AdminPharmacySummary(
                tenantId = "tenant-shree-pharma",
                name = "Shree Ganesh Medical Store",
                ownerEmail = "ganesh.meds@example.com",
                status = "SUSPENDED",
                userCount = 2,
                salesCount = 41,
                purchasesCount = 9,
                productsCount = 115,
                createdAt = now - 60 * DAY_MS
            ),
            AdminPharmacySummary(
                tenantId = "tenant-healthfirst",
                name = "HealthFirst 24x7 Chemist",
                ownerEmail = "manager@healthfirst247.in",
                status = "ACTIVE",
                userCount = 11,
                salesCount = 524,
                purchasesCount = 86,
                productsCount = 610,
                createdAt = now - 45 * DAY_MS
            )
        )
    }
}
