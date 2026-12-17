"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.reactivateTenant = exports.suspendTenant = exports.fetchAdminPharmacies = exports.fetchAdminStats = exports.updateStoreSettings = exports.revokeEmployee = exports.activateEmployee = exports.deactivateEmployee = exports.changeUserRole = exports.addEmployee = exports.stockAdjustment = exports.createBatch = exports.updateProduct = exports.createProduct = exports.recordSupplierPayment = exports.recordCustomerPayment = exports.createPurchaseReturn = exports.createPurchase = exports.createSalesReturn = exports.createSale = exports.createPharmacy = void 0;
const functions = require("firebase-functions");
const admin = require("firebase-admin");
admin.initializeApp();
const db = admin.firestore();
const regionalFunctions = functions.region("asia-southeast1");
// ----------------------------------------------------------------------
// AUTH & CONTEXT VERIFICATION HELPERS
// ----------------------------------------------------------------------
async function verifyContext(context) {
    if (!context.auth)
        throw new functions.https.HttpsError("unauthenticated", "Must be logged in.");
    const uid = context.auth.uid;
    const email = context.auth.token.email || "";
    const membershipSnap = await db.collection("memberships").doc(uid).get();
    if (!membershipSnap.exists)
        throw new functions.https.HttpsError("permission-denied", "No active membership found.");
    const membership = membershipSnap.data();
    if (membership?.status !== "ACTIVE")
        throw new functions.https.HttpsError("permission-denied", "Membership is revoked or inactive.");
    const tenantId = membership.tenantId;
    const role = membership.role || "STAFF";
    const tenantSnap = await db.collection("tenants").doc(tenantId).get();
    if (!tenantSnap.exists)
        throw new functions.https.HttpsError("not-found", "Pharmacy not found.");
    if (tenantSnap.data()?.status !== "ACTIVE")
        throw new functions.https.HttpsError("permission-denied", "Pharmacy is suspended.");
    return { uid, email, tenantId, role };
}
async function verifyPlatformAdmin(context) {
    if (!context.auth)
        throw new functions.https.HttpsError("unauthenticated", "Must be logged in.");
    const adminSnap = await db.collection("platform_admins").doc(context.auth.uid).get();
    if (!adminSnap.exists)
        throw new functions.https.HttpsError("permission-denied", "Not authorized as Platform Admin.");
    return context.auth.uid;
}
// ----------------------------------------------------------------------
// ONBOARDING / CREATE PHARMACY
// ----------------------------------------------------------------------
exports.createPharmacy = regionalFunctions.https.onCall(async (data, context) => {
    if (!context.auth)
        throw new functions.https.HttpsError("unauthenticated", "Must be logged in.");
    const uid = context.auth.uid;
    const email = context.auth.token.email || "";
    const { name, legalName, phone, address, gstin, ownerName } = data;
    if (!name || name.trim() === "")
        throw new functions.https.HttpsError("invalid-argument", "Pharmacy name is required.");
    // Check if user already has a membership
    const existingMembership = await db.collection("memberships").doc(uid).get();
    if (existingMembership.exists && existingMembership.data()?.status === "ACTIVE") {
        throw new functions.https.HttpsError("already-exists", "User already belongs to a pharmacy.");
    }
    const tenantRef = db.collection("tenants").doc();
    const tenantId = tenantRef.id;
    await db.runTransaction(async (transaction) => {
        // Create Tenant
        transaction.set(tenantRef, {
            name: name.trim(),
            legalName: legalName || name.trim(),
            phone: phone || "",
            email: email,
            address: address || "",
            gstin: gstin || "",
            status: "ACTIVE",
            createdAt: admin.firestore.FieldValue.serverTimestamp()
        });
        // Set user as OWNER
        const membershipRef = db.collection("memberships").doc(uid);
        transaction.set(membershipRef, {
            uid,
            email,
            name: ownerName || email.split("@")[0],
            role: "OWNER",
            status: "ACTIVE",
            tenantId: tenantId,
            joinedAt: admin.firestore.FieldValue.serverTimestamp()
        });
        // Initialize counters & settings
        const counterRef = db.collection(`tenants/${tenantId}/settings`).doc("counters");
        transaction.set(counterRef, {
            nextInvoiceNumber: 1001,
            nextPurchaseNumber: 2001
        });
        const storeRef = db.collection(`tenants/${tenantId}/settings`).doc("store");
        transaction.set(storeRef, {
            storeName: name.trim(),
            legalName: legalName || name.trim(),
            phone: phone || "",
            email: email,
            address: address || "",
            gstin: gstin || "",
            invoicePrefix: "INV",
            taxRate: 12.0,
            lowStockThreshold: 10
        });
        // Audit Log
        const auditRef = db.collection(`tenants/${tenantId}/audit_logs`).doc();
        transaction.set(auditRef, {
            action: "CREATE_PHARMACY",
            actorUid: uid,
            actorEmail: email,
            targetTenant: tenantId,
            details: `Created pharmacy ${name}`,
            timestamp: admin.firestore.FieldValue.serverTimestamp()
        });
    });
    return { success: true, tenantId };
});
// ----------------------------------------------------------------------
// SALES / BILLING (ATOMIC)
// ----------------------------------------------------------------------
exports.createSale = regionalFunctions.https.onCall(async (data, context) => {
    const { uid, email, tenantId } = await verifyContext(context);
    const { customerId, customerName, items, paymentMethod, amountPaid } = data;
    if (!items || items.length === 0)
        throw new functions.https.HttpsError("invalid-argument", "Items cannot be empty.");
    return await db.runTransaction(async (transaction) => {
        const batchRefs = items.map((item) => db.collection(`tenants/${tenantId}/batches`).doc(item.batchId));
        const batchSnaps = await transaction.getAll(...batchRefs);
        const counterRef = db.collection(`tenants/${tenantId}/settings`).doc("counters");
        const counterSnap = await transaction.get(counterRef);
        let totalAmount = 0;
        const now = Date.now();
        // 1. Validation Phase
        batchSnaps.forEach((snap, index) => {
            if (!snap.exists)
                throw new functions.https.HttpsError("not-found", `Batch ${items[index].batchId} not found.`);
            const batch = snap.data();
            const requestedItem = items[index];
            if (batch.expiryDate && batch.expiryDate < now) {
                throw new functions.https.HttpsError("failed-precondition", `Batch ${batch.batchNumber || requestedItem.batchId} has expired.`);
            }
            if (batch.quantity < requestedItem.quantity) {
                throw new functions.https.HttpsError("failed-precondition", `Insufficient stock for batch ${batch.batchNumber || requestedItem.batchId}. Available: ${batch.quantity}, Requested: ${requestedItem.quantity}`);
            }
            totalAmount += (requestedItem.quantity * requestedItem.price);
        });
        // 2. Invoice Generation
        let nextInvoice = 1001;
        if (counterSnap.exists) {
            nextInvoice = counterSnap.data()?.nextInvoiceNumber || 1001;
        }
        const invoiceNumber = `INV-${nextInvoice}`;
        transaction.set(counterRef, { nextInvoiceNumber: nextInvoice + 1 }, { merge: true });
        // 3. Create Sale Record
        const saleRef = db.collection(`tenants/${tenantId}/sales`).doc();
        const paid = amountPaid !== undefined ? amountPaid : totalAmount;
        const saleData = {
            invoiceNumber,
            customerId: customerId || "",
            customerName: customerName || "Walk-in Customer",
            totalAmount,
            amountPaid: paid,
            paymentMethod: paymentMethod || "Cash",
            status: "COMPLETED",
            timestamp: admin.firestore.FieldValue.serverTimestamp(),
            createdBy: uid
        };
        transaction.set(saleRef, saleData);
        // 4. Record Items, Stock Deductions, and Ledger Movements
        items.forEach((item, index) => {
            const saleItemRef = db.collection(`tenants/${tenantId}/sales/${saleRef.id}/items`).doc();
            transaction.set(saleItemRef, {
                batchId: item.batchId,
                batchNumber: item.batchNumber || "",
                productId: item.productId,
                productName: item.productName || "",
                quantity: item.quantity,
                price: item.price,
                subtotal: item.quantity * item.price
            });
            // Decrement Batch Stock
            transaction.update(batchRefs[index], {
                quantity: admin.firestore.FieldValue.increment(-item.quantity),
                updatedAt: admin.firestore.FieldValue.serverTimestamp()
            });
            // Decrement Product Total Stock
            const productRef = db.collection(`tenants/${tenantId}/products`).doc(item.productId);
            transaction.update(productRef, {
                totalStock: admin.firestore.FieldValue.increment(-item.quantity)
            });
            // Record Movement
            const movementRef = db.collection(`tenants/${tenantId}/stock_movements`).doc();
            transaction.set(movementRef, {
                productId: item.productId,
                batchId: item.batchId,
                quantity: item.quantity,
                direction: "OUT",
                movementType: "SALE",
                referenceId: saleRef.id,
                reason: `Sale ${invoiceNumber}`,
                timestamp: admin.firestore.FieldValue.serverTimestamp(),
                userId: uid
            });
        });
        // 5. Customer Dues updating
        if (customerId && paid < totalAmount) {
            const due = totalAmount - paid;
            const customerRef = db.collection(`tenants/${tenantId}/customers`).doc(customerId);
            transaction.update(customerRef, {
                balance: admin.firestore.FieldValue.increment(due)
            });
        }
        // 6. Audit Log
        const auditRef = db.collection(`tenants/${tenantId}/audit_logs`).doc();
        transaction.set(auditRef, {
            action: "CREATE_SALE",
            actorUid: uid,
            actorEmail: email,
            targetTenant: tenantId,
            referenceId: saleRef.id,
            details: `Completed sale ${invoiceNumber} for ₹${totalAmount}`,
            timestamp: admin.firestore.FieldValue.serverTimestamp()
        });
        return { success: true, invoiceNumber, saleId: saleRef.id, totalAmount, amountPaid: paid };
    });
});
// ----------------------------------------------------------------------
// SALES RETURNS (ATOMIC)
// ----------------------------------------------------------------------
exports.createSalesReturn = regionalFunctions.https.onCall(async (data, context) => {
    const { uid, email, tenantId } = await verifyContext(context);
    const { saleId, items, reason } = data;
    if (!saleId || !items || items.length === 0) {
        throw new functions.https.HttpsError("invalid-argument", "saleId and items are required.");
    }
    return await db.runTransaction(async (transaction) => {
        const saleRef = db.collection(`tenants/${tenantId}/sales`).doc(saleId);
        const saleSnap = await transaction.get(saleRef);
        if (!saleSnap.exists)
            throw new functions.https.HttpsError("not-found", "Sale not found.");
        const sale = saleSnap.data();
        let totalRefund = 0;
        // Process return items
        items.forEach((item) => {
            totalRefund += (item.quantity * item.price);
            // Restore batch stock
            const batchRef = db.collection(`tenants/${tenantId}/batches`).doc(item.batchId);
            transaction.update(batchRef, {
                quantity: admin.firestore.FieldValue.increment(item.quantity),
                updatedAt: admin.firestore.FieldValue.serverTimestamp()
            });
            // Restore product stock
            const productRef = db.collection(`tenants/${tenantId}/products`).doc(item.productId);
            transaction.update(productRef, {
                totalStock: admin.firestore.FieldValue.increment(item.quantity)
            });
            // Stock movement
            const movementRef = db.collection(`tenants/${tenantId}/stock_movements`).doc();
            transaction.set(movementRef, {
                productId: item.productId,
                batchId: item.batchId,
                quantity: item.quantity,
                direction: "IN",
                movementType: "SALES_RETURN",
                referenceId: saleId,
                reason: reason || "Customer return",
                timestamp: admin.firestore.FieldValue.serverTimestamp(),
                userId: uid
            });
        });
        // Adjust customer balance dues if customer existed
        if (sale.customerId) {
            const customerRef = db.collection(`tenants/${tenantId}/customers`).doc(sale.customerId);
            transaction.update(customerRef, {
                balance: admin.firestore.FieldValue.increment(-totalRefund)
            });
        }
        // Record Return
        const returnRef = db.collection(`tenants/${tenantId}/sales_returns`).doc();
        transaction.set(returnRef, {
            saleId,
            invoiceNumber: sale.invoiceNumber || "",
            customerId: sale.customerId || "",
            totalRefund,
            reason: reason || "Return",
            timestamp: admin.firestore.FieldValue.serverTimestamp(),
            createdBy: uid
        });
        // Audit Log
        const auditRef = db.collection(`tenants/${tenantId}/audit_logs`).doc();
        transaction.set(auditRef, {
            action: "CREATE_SALES_RETURN",
            actorUid: uid,
            actorEmail: email,
            targetTenant: tenantId,
            referenceId: returnRef.id,
            details: `Returned items for sale ${sale.invoiceNumber}, refund: ₹${totalRefund}`,
            timestamp: admin.firestore.FieldValue.serverTimestamp()
        });
        return { success: true, returnId: returnRef.id, totalRefund };
    });
});
// ----------------------------------------------------------------------
// PURCHASES (ATOMIC)
// ----------------------------------------------------------------------
exports.createPurchase = regionalFunctions.https.onCall(async (data, context) => {
    const { uid, email, tenantId, role } = await verifyContext(context);
    if (role !== "OWNER" && role !== "MANAGER") {
        throw new functions.https.HttpsError("permission-denied", "Only OWNER or MANAGER can record purchases.");
    }
    const { supplierId, supplierName, invoiceNumber, purchaseDate, items, amountPaid, paymentMethod } = data;
    if (!items || items.length === 0)
        throw new functions.https.HttpsError("invalid-argument", "Items cannot be empty.");
    return await db.runTransaction(async (transaction) => {
        let totalAmount = 0;
        items.forEach((item) => {
            totalAmount += (item.quantity * item.purchasePrice);
        });
        const paid = amountPaid || 0;
        const outstanding = totalAmount - paid;
        if (outstanding < 0) {
            throw new functions.https.HttpsError("invalid-argument", "Amount paid cannot exceed total purchase amount.");
        }
        let paymentStatus = "UNPAID";
        if (paid > 0 && outstanding > 0)
            paymentStatus = "PARTIAL";
        if (outstanding === 0)
            paymentStatus = "PAID";
        const purchaseRef = db.collection(`tenants/${tenantId}/purchases`).doc();
        // 1. Create Purchase
        transaction.set(purchaseRef, {
            invoiceNumber: invoiceNumber || purchaseRef.id,
            supplierId: supplierId || "",
            supplierName: supplierName || "General Supplier",
            purchaseDate: purchaseDate || Date.now(),
            totalAmount,
            amountPaid: paid,
            outstanding,
            paymentStatus,
            paymentMethod: paymentMethod || "Cash",
            timestamp: admin.firestore.FieldValue.serverTimestamp(),
            createdBy: uid
        });
        // 2. Process Items & Batches
        items.forEach((item) => {
            const itemRef = db.collection(`tenants/${tenantId}/purchases/${purchaseRef.id}/items`).doc();
            transaction.set(itemRef, {
                productId: item.productId,
                productName: item.productName || "",
                batchId: item.batchId || "",
                batchNumber: item.batchNumber || "",
                expiryDate: item.expiryDate || 0,
                quantity: item.quantity,
                purchasePrice: item.purchasePrice,
                sellingPrice: item.sellingPrice,
                subtotal: item.quantity * item.purchasePrice
            });
            // Upsert Batch
            const batchDocRef = item.batchId
                ? db.collection(`tenants/${tenantId}/batches`).doc(item.batchId)
                : db.collection(`tenants/${tenantId}/batches`).doc();
            transaction.set(batchDocRef, {
                productId: item.productId,
                batchNumber: item.batchNumber,
                expiryDate: item.expiryDate,
                purchasePrice: item.purchasePrice,
                sellingPrice: item.sellingPrice,
                quantity: admin.firestore.FieldValue.increment(item.quantity),
                updatedAt: admin.firestore.FieldValue.serverTimestamp()
            }, { merge: true });
            // Global Product Stock increment
            const productRef = db.collection(`tenants/${tenantId}/products`).doc(item.productId);
            transaction.update(productRef, {
                totalStock: admin.firestore.FieldValue.increment(item.quantity),
                purchasePrice: item.purchasePrice,
                sellingPrice: item.sellingPrice
            });
            // Stock Movement
            const movementRef = db.collection(`tenants/${tenantId}/stock_movements`).doc();
            transaction.set(movementRef, {
                productId: item.productId,
                batchId: batchDocRef.id,
                quantity: item.quantity,
                direction: "IN",
                movementType: "PURCHASE",
                referenceId: purchaseRef.id,
                reason: `Purchase Inv: ${invoiceNumber || purchaseRef.id}`,
                timestamp: admin.firestore.FieldValue.serverTimestamp(),
                userId: uid
            });
        });
        // 3. Update Supplier Balance
        if (supplierId && outstanding > 0) {
            const supplierRef = db.collection(`tenants/${tenantId}/suppliers`).doc(supplierId);
            transaction.set(supplierRef, {
                balance: admin.firestore.FieldValue.increment(outstanding)
            }, { merge: true });
        }
        // 4. Audit Log
        const auditRef = db.collection(`tenants/${tenantId}/audit_logs`).doc();
        transaction.set(auditRef, {
            action: "CREATE_PURCHASE",
            actorUid: uid,
            actorEmail: email,
            targetTenant: tenantId,
            referenceId: purchaseRef.id,
            details: `Created purchase ${invoiceNumber} for ₹${totalAmount}, outstanding: ₹${outstanding}`,
            timestamp: admin.firestore.FieldValue.serverTimestamp()
        });
        return { success: true, purchaseId: purchaseRef.id, totalAmount, outstanding, paymentStatus };
    });
});
// ----------------------------------------------------------------------
// PURCHASE RETURNS (ATOMIC)
// ----------------------------------------------------------------------
exports.createPurchaseReturn = regionalFunctions.https.onCall(async (data, context) => {
    const { uid, email, tenantId, role } = await verifyContext(context);
    if (role !== "OWNER" && role !== "MANAGER") {
        throw new functions.https.HttpsError("permission-denied", "Only OWNER or MANAGER can record purchase returns.");
    }
    const { purchaseId, supplierId, items, reason } = data;
    if (!purchaseId || !items || items.length === 0) {
        throw new functions.https.HttpsError("invalid-argument", "purchaseId and items required.");
    }
    return await db.runTransaction(async (transaction) => {
        let totalAmount = 0;
        items.forEach((item) => {
            totalAmount += (item.quantity * item.purchasePrice);
            // Deduct batch stock
            const batchRef = db.collection(`tenants/${tenantId}/batches`).doc(item.batchId);
            transaction.update(batchRef, {
                quantity: admin.firestore.FieldValue.increment(-item.quantity),
                updatedAt: admin.firestore.FieldValue.serverTimestamp()
            });
            // Deduct product stock
            const productRef = db.collection(`tenants/${tenantId}/products`).doc(item.productId);
            transaction.update(productRef, {
                totalStock: admin.firestore.FieldValue.increment(-item.quantity)
            });
            // Stock movement
            const movementRef = db.collection(`tenants/${tenantId}/stock_movements`).doc();
            transaction.set(movementRef, {
                productId: item.productId,
                batchId: item.batchId,
                quantity: item.quantity,
                direction: "OUT",
                movementType: "PURCHASE_RETURN",
                referenceId: purchaseId,
                reason: reason || "Purchase return",
                timestamp: admin.firestore.FieldValue.serverTimestamp(),
                userId: uid
            });
        });
        // Deduct supplier balance
        if (supplierId) {
            const supplierRef = db.collection(`tenants/${tenantId}/suppliers`).doc(supplierId);
            transaction.update(supplierRef, {
                balance: admin.firestore.FieldValue.increment(-totalAmount)
            });
        }
        // Record Return
        const returnRef = db.collection(`tenants/${tenantId}/purchase_returns`).doc();
        transaction.set(returnRef, {
            purchaseId,
            supplierId: supplierId || "",
            totalAmount,
            reason: reason || "Return",
            timestamp: admin.firestore.FieldValue.serverTimestamp(),
            createdBy: uid
        });
        // Audit Log
        const auditRef = db.collection(`tenants/${tenantId}/audit_logs`).doc();
        transaction.set(auditRef, {
            action: "CREATE_PURCHASE_RETURN",
            actorUid: uid,
            actorEmail: email,
            targetTenant: tenantId,
            referenceId: returnRef.id,
            details: `Purchase return for purchase ${purchaseId}, amount: ₹${totalAmount}`,
            timestamp: admin.firestore.FieldValue.serverTimestamp()
        });
        return { success: true, returnId: returnRef.id, totalAmount };
    });
});
// ----------------------------------------------------------------------
// CUSTOMER PAYMENTS (ATOMIC)
// ----------------------------------------------------------------------
exports.recordCustomerPayment = regionalFunctions.https.onCall(async (data, context) => {
    const { uid, email, tenantId } = await verifyContext(context);
    const { customerId, customerName, amount, paymentMethod, reference } = data;
    if (!customerId || !amount || amount <= 0) {
        throw new functions.https.HttpsError("invalid-argument", "Valid customerId and positive amount required.");
    }
    return await db.runTransaction(async (transaction) => {
        const customerRef = db.collection(`tenants/${tenantId}/customers`).doc(customerId);
        const customerSnap = await transaction.get(customerRef);
        if (!customerSnap.exists)
            throw new functions.https.HttpsError("not-found", "Customer not found.");
        // Decrement balance dues
        transaction.update(customerRef, {
            balance: admin.firestore.FieldValue.increment(-amount)
        });
        // Create Payment record
        const paymentRef = db.collection(`tenants/${tenantId}/customer_payments`).doc();
        transaction.set(paymentRef, {
            customerId,
            customerName: customerName || customerSnap.data()?.name || "Customer",
            amount,
            paymentMethod: paymentMethod || "Cash",
            reference: reference || "",
            timestamp: admin.firestore.FieldValue.serverTimestamp(),
            createdBy: uid
        });
        // Audit Log
        const auditRef = db.collection(`tenants/${tenantId}/audit_logs`).doc();
        transaction.set(auditRef, {
            action: "CUSTOMER_PAYMENT",
            actorUid: uid,
            actorEmail: email,
            targetTenant: tenantId,
            referenceId: paymentRef.id,
            details: `Recorded ₹${amount} customer payment from ${customerName || customerId}`,
            timestamp: admin.firestore.FieldValue.serverTimestamp()
        });
        return { success: true, paymentId: paymentRef.id };
    });
});
// ----------------------------------------------------------------------
// SUPPLIER PAYMENTS (ATOMIC)
// ----------------------------------------------------------------------
exports.recordSupplierPayment = regionalFunctions.https.onCall(async (data, context) => {
    const { uid, email, tenantId, role } = await verifyContext(context);
    if (role !== "OWNER" && role !== "MANAGER") {
        throw new functions.https.HttpsError("permission-denied", "Only OWNER or MANAGER can record supplier payments.");
    }
    const { supplierId, supplierName, purchaseId, amount, paymentMethod, reference } = data;
    if (!supplierId || !amount || amount <= 0) {
        throw new functions.https.HttpsError("invalid-argument", "Valid supplierId and positive amount required.");
    }
    return await db.runTransaction(async (transaction) => {
        const supplierRef = db.collection(`tenants/${tenantId}/suppliers`).doc(supplierId);
        const supplierSnap = await transaction.get(supplierRef);
        if (!supplierSnap.exists)
            throw new functions.https.HttpsError("not-found", "Supplier not found.");
        const currentBalance = supplierSnap.data()?.balance || 0;
        if (amount > currentBalance) {
            throw new functions.https.HttpsError("invalid-argument", `Payment of ₹${amount} exceeds supplier balance of ₹${currentBalance}.`);
        }
        // Decrement supplier balance
        transaction.update(supplierRef, {
            balance: admin.firestore.FieldValue.increment(-amount)
        });
        // If specific purchase is targeted, adjust purchase outstanding
        if (purchaseId) {
            const purchaseRef = db.collection(`tenants/${tenantId}/purchases`).doc(purchaseId);
            const purchaseSnap = await transaction.get(purchaseRef);
            if (purchaseSnap.exists) {
                const purchase = purchaseSnap.data();
                const newOutstanding = Math.max(0, (purchase.outstanding || 0) - amount);
                const newPaid = (purchase.amountPaid || 0) + amount;
                let status = "PARTIAL";
                if (newOutstanding === 0)
                    status = "PAID";
                transaction.update(purchaseRef, {
                    amountPaid: newPaid,
                    outstanding: newOutstanding,
                    paymentStatus: status
                });
            }
        }
        // Create Supplier Payment record
        const paymentRef = db.collection(`tenants/${tenantId}/supplier_payments`).doc();
        transaction.set(paymentRef, {
            supplierId,
            supplierName: supplierName || supplierSnap.data()?.name || "Supplier",
            purchaseId: purchaseId || "",
            amount,
            paymentMethod: paymentMethod || "Bank Transfer",
            reference: reference || "",
            timestamp: admin.firestore.FieldValue.serverTimestamp(),
            createdBy: uid
        });
        // Audit Log
        const auditRef = db.collection(`tenants/${tenantId}/audit_logs`).doc();
        transaction.set(auditRef, {
            action: "SUPPLIER_PAYMENT",
            actorUid: uid,
            actorEmail: email,
            targetTenant: tenantId,
            referenceId: paymentRef.id,
            details: `Paid ₹${amount} to supplier ${supplierName || supplierId}`,
            timestamp: admin.firestore.FieldValue.serverTimestamp()
        });
        return { success: true, paymentId: paymentRef.id };
    });
});
// ----------------------------------------------------------------------
// PRODUCTS & BATCHES CRUD (SECURE)
// ----------------------------------------------------------------------
exports.createProduct = regionalFunctions.https.onCall(async (data, context) => {
    const { uid, email, tenantId, role } = await verifyContext(context);
    if (role === "STAFF")
        throw new functions.https.HttpsError("permission-denied", "Staff cannot create products.");
    const { name, code, genericName, category, manufacturer, unit, purchasePrice, sellingPrice, reorderLevel, taxRate } = data;
    if (!name)
        throw new functions.https.HttpsError("invalid-argument", "Medicine name is required.");
    // Check unique code in tenant
    if (code) {
        const existing = await db.collection(`tenants/${tenantId}/products`).where("code", "==", code.trim()).get();
        if (!existing.empty)
            throw new functions.https.HttpsError("already-exists", `Product code '${code}' already exists.`);
    }
    const productRef = db.collection(`tenants/${tenantId}/products`).doc();
    const productData = {
        name: name.trim(),
        code: (code || "").trim(),
        genericName: genericName || "",
        category: category || "General",
        manufacturer: manufacturer || "",
        unit: unit || "Strip",
        purchasePrice: purchasePrice || 0.0,
        sellingPrice: sellingPrice || 0.0,
        reorderLevel: reorderLevel || 10,
        taxRate: taxRate || 0.0,
        totalStock: 0,
        createdAt: admin.firestore.FieldValue.serverTimestamp()
    };
    await productRef.set(productData);
    await db.collection(`tenants/${tenantId}/audit_logs`).doc().set({
        action: "CREATE_PRODUCT",
        actorUid: uid,
        actorEmail: email,
        targetTenant: tenantId,
        referenceId: productRef.id,
        details: `Created product ${name}`,
        timestamp: admin.firestore.FieldValue.serverTimestamp()
    });
    return { success: true, productId: productRef.id };
});
exports.updateProduct = regionalFunctions.https.onCall(async (data, context) => {
    const { uid, email, tenantId, role } = await verifyContext(context);
    if (role === "STAFF")
        throw new functions.https.HttpsError("permission-denied", "Staff cannot modify products.");
    const { productId, name, code, genericName, category, manufacturer, unit, purchasePrice, sellingPrice, reorderLevel, taxRate } = data;
    if (!productId)
        throw new functions.https.HttpsError("invalid-argument", "productId is required.");
    const productRef = db.collection(`tenants/${tenantId}/products`).doc(productId);
    await productRef.update({
        name: name.trim(),
        code: (code || "").trim(),
        genericName: genericName || "",
        category: category || "General",
        manufacturer: manufacturer || "",
        unit: unit || "Strip",
        purchasePrice: purchasePrice || 0.0,
        sellingPrice: sellingPrice || 0.0,
        reorderLevel: reorderLevel || 10,
        taxRate: taxRate || 0.0
    });
    await db.collection(`tenants/${tenantId}/audit_logs`).doc().set({
        action: "UPDATE_PRODUCT",
        actorUid: uid,
        actorEmail: email,
        targetTenant: tenantId,
        referenceId: productId,
        details: `Updated product ${name}`,
        timestamp: admin.firestore.FieldValue.serverTimestamp()
    });
    return { success: true };
});
exports.createBatch = regionalFunctions.https.onCall(async (data, context) => {
    const { uid, email, tenantId, role } = await verifyContext(context);
    if (role === "STAFF")
        throw new functions.https.HttpsError("permission-denied", "Staff cannot add batches directly.");
    const { productId, batchNumber, expiryDate, purchasePrice, sellingPrice, quantity } = data;
    if (!productId || !batchNumber)
        throw new functions.https.HttpsError("invalid-argument", "productId and batchNumber are required.");
    const qty = quantity || 0;
    return await db.runTransaction(async (transaction) => {
        const batchRef = db.collection(`tenants/${tenantId}/batches`).doc();
        transaction.set(batchRef, {
            productId,
            batchNumber: batchNumber.trim(),
            expiryDate: expiryDate || 0,
            purchasePrice: purchasePrice || 0.0,
            sellingPrice: sellingPrice || 0.0,
            quantity: qty,
            updatedAt: admin.firestore.FieldValue.serverTimestamp()
        });
        if (qty > 0) {
            const productRef = db.collection(`tenants/${tenantId}/products`).doc(productId);
            transaction.update(productRef, {
                totalStock: admin.firestore.FieldValue.increment(qty)
            });
            const movementRef = db.collection(`tenants/${tenantId}/stock_movements`).doc();
            transaction.set(movementRef, {
                productId,
                batchId: batchRef.id,
                quantity: qty,
                direction: "IN",
                movementType: "ADJUSTMENT",
                referenceId: batchRef.id,
                reason: "Initial batch creation",
                timestamp: admin.firestore.FieldValue.serverTimestamp(),
                userId: uid
            });
        }
        const auditRef = db.collection(`tenants/${tenantId}/audit_logs`).doc();
        transaction.set(auditRef, {
            action: "CREATE_BATCH",
            actorUid: uid,
            actorEmail: email,
            targetTenant: tenantId,
            referenceId: batchRef.id,
            details: `Created batch ${batchNumber} with qty ${qty}`,
            timestamp: admin.firestore.FieldValue.serverTimestamp()
        });
        return { success: true, batchId: batchRef.id };
    });
});
exports.stockAdjustment = regionalFunctions.https.onCall(async (data, context) => {
    const { uid, email, tenantId, role } = await verifyContext(context);
    if (role !== "OWNER" && role !== "MANAGER") {
        throw new functions.https.HttpsError("permission-denied", "Only OWNER or MANAGER can adjust stock.");
    }
    const { productId, batchId, quantityChange, reason } = data;
    if (!productId || !batchId || quantityChange === 0) {
        throw new functions.https.HttpsError("invalid-argument", "Invalid adjustment arguments.");
    }
    return await db.runTransaction(async (transaction) => {
        const batchRef = db.collection(`tenants/${tenantId}/batches`).doc(batchId);
        const batchSnap = await transaction.get(batchRef);
        if (!batchSnap.exists)
            throw new functions.https.HttpsError("not-found", "Batch not found.");
        const currentQty = batchSnap.data()?.quantity || 0;
        const newQty = currentQty + quantityChange;
        if (newQty < 0) {
            throw new functions.https.HttpsError("failed-precondition", `Adjustment causes negative stock. Current: ${currentQty}, change: ${quantityChange}`);
        }
        transaction.update(batchRef, {
            quantity: newQty,
            updatedAt: admin.firestore.FieldValue.serverTimestamp()
        });
        const productRef = db.collection(`tenants/${tenantId}/products`).doc(productId);
        transaction.update(productRef, {
            totalStock: admin.firestore.FieldValue.increment(quantityChange)
        });
        const movementRef = db.collection(`tenants/${tenantId}/stock_movements`).doc();
        transaction.set(movementRef, {
            productId,
            batchId,
            quantity: Math.abs(quantityChange),
            direction: quantityChange > 0 ? "IN" : "OUT",
            movementType: "ADJUSTMENT",
            referenceId: batchId,
            reason: reason || "Manual adjustment",
            timestamp: admin.firestore.FieldValue.serverTimestamp(),
            userId: uid
        });
        const auditRef = db.collection(`tenants/${tenantId}/audit_logs`).doc();
        transaction.set(auditRef, {
            action: "STOCK_ADJUSTMENT",
            actorUid: uid,
            actorEmail: email,
            targetTenant: tenantId,
            referenceId: batchId,
            details: `Adjusted stock by ${quantityChange} (Reason: ${reason})`,
            timestamp: admin.firestore.FieldValue.serverTimestamp()
        });
        return { success: true, newQuantity: newQty };
    });
});
// ----------------------------------------------------------------------
// USER & ROLE MANAGEMENT (OWNER ONLY)
// ----------------------------------------------------------------------
exports.addEmployee = regionalFunctions.https.onCall(async (data, context) => {
    const { uid, email, tenantId, role } = await verifyContext(context);
    if (role !== "OWNER")
        throw new functions.https.HttpsError("permission-denied", "Only OWNER can add employees.");
    const { targetEmail, name, newRole, targetUid } = data;
    if (!targetEmail || !newRole)
        throw new functions.https.HttpsError("invalid-argument", "targetEmail and newRole required.");
    // Strict role validation
    if (newRole !== "MANAGER" && newRole !== "STAFF") {
        throw new functions.https.HttpsError("invalid-argument", "Role must be MANAGER or STAFF. Cannot create another OWNER.");
    }
    // Determine target UID from argument or by looking up users
    let employeeUid = targetUid;
    if (!employeeUid) {
        try {
            const userRecord = await admin.auth().getUserByEmail(targetEmail.trim());
            employeeUid = userRecord.uid;
        }
        catch (e) {
            // If user doesn't exist yet, we generate a placeholder doc ID keyed by email hash/uuid
            employeeUid = "emp_" + Buffer.from(targetEmail).toString("hex").substring(0, 16);
        }
    }
    // Set membership
    await db.collection("memberships").doc(employeeUid).set({
        uid: employeeUid,
        email: targetEmail.trim(),
        name: name || targetEmail.split("@")[0],
        role: newRole,
        status: "ACTIVE",
        tenantId,
        joinedAt: admin.firestore.FieldValue.serverTimestamp()
    });
    await db.collection(`tenants/${tenantId}/audit_logs`).doc().set({
        action: "ADD_EMPLOYEE",
        actorUid: uid,
        actorEmail: email,
        targetTenant: tenantId,
        referenceId: employeeUid,
        details: `Added ${targetEmail} as ${newRole}`,
        timestamp: admin.firestore.FieldValue.serverTimestamp()
    });
    return { success: true, employeeUid };
});
exports.changeUserRole = regionalFunctions.https.onCall(async (data, context) => {
    const { uid, email, tenantId, role } = await verifyContext(context);
    if (role !== "OWNER")
        throw new functions.https.HttpsError("permission-denied", "Only OWNER can change user roles.");
    const { targetUid, newRole } = data;
    if (!targetUid || !newRole)
        throw new functions.https.HttpsError("invalid-argument", "targetUid and newRole required.");
    // Cannot modify own role
    if (targetUid === uid) {
        throw new functions.https.HttpsError("invalid-argument", "Owner cannot modify their own role.");
    }
    // Role cannot be OWNER
    if (newRole !== "MANAGER" && newRole !== "STAFF") {
        throw new functions.https.HttpsError("invalid-argument", "Role must be MANAGER or STAFF.");
    }
    const membershipRef = db.collection("memberships").doc(targetUid);
    const membershipSnap = await membershipRef.get();
    if (!membershipSnap.exists || membershipSnap.data()?.tenantId !== tenantId) {
        throw new functions.https.HttpsError("not-found", "User is not a member of your pharmacy.");
    }
    await membershipRef.update({
        role: newRole
    });
    await db.collection(`tenants/${tenantId}/audit_logs`).doc().set({
        action: "CHANGE_USER_ROLE",
        actorUid: uid,
        actorEmail: email,
        targetTenant: tenantId,
        referenceId: targetUid,
        details: `Changed role of user ${targetUid} to ${newRole}`,
        timestamp: admin.firestore.FieldValue.serverTimestamp()
    });
    return { success: true };
});
exports.deactivateEmployee = regionalFunctions.https.onCall(async (data, context) => {
    const { uid, email, tenantId, role } = await verifyContext(context);
    if (role !== "OWNER")
        throw new functions.https.HttpsError("permission-denied", "Only OWNER can deactivate employees.");
    const { targetUid } = data;
    if (!targetUid)
        throw new functions.https.HttpsError("invalid-argument", "targetUid required.");
    if (targetUid === uid)
        throw new functions.https.HttpsError("invalid-argument", "Cannot deactivate your own OWNER account.");
    const membershipRef = db.collection("memberships").doc(targetUid);
    const membershipSnap = await membershipRef.get();
    if (!membershipSnap.exists || membershipSnap.data()?.tenantId !== tenantId) {
        throw new functions.https.HttpsError("not-found", "User not found in pharmacy.");
    }
    await membershipRef.update({ status: "INACTIVE" });
    await db.collection(`tenants/${tenantId}/audit_logs`).doc().set({
        action: "DEACTIVATE_EMPLOYEE",
        actorUid: uid,
        actorEmail: email,
        targetTenant: tenantId,
        referenceId: targetUid,
        details: `Deactivated employee ${targetUid}`,
        timestamp: admin.firestore.FieldValue.serverTimestamp()
    });
    return { success: true };
});
exports.activateEmployee = regionalFunctions.https.onCall(async (data, context) => {
    const { uid, email, tenantId, role } = await verifyContext(context);
    if (role !== "OWNER")
        throw new functions.https.HttpsError("permission-denied", "Only OWNER can activate employees.");
    const { targetUid } = data;
    if (!targetUid)
        throw new functions.https.HttpsError("invalid-argument", "targetUid required.");
    const membershipRef = db.collection("memberships").doc(targetUid);
    await membershipRef.update({ status: "ACTIVE" });
    await db.collection(`tenants/${tenantId}/audit_logs`).doc().set({
        action: "ACTIVATE_EMPLOYEE",
        actorUid: uid,
        actorEmail: email,
        targetTenant: tenantId,
        referenceId: targetUid,
        details: `Activated employee ${targetUid}`,
        timestamp: admin.firestore.FieldValue.serverTimestamp()
    });
    return { success: true };
});
exports.revokeEmployee = regionalFunctions.https.onCall(async (data, context) => {
    const { uid, email, tenantId, role } = await verifyContext(context);
    if (role !== "OWNER")
        throw new functions.https.HttpsError("permission-denied", "Only OWNER can revoke employees.");
    const { targetUid } = data;
    if (!targetUid)
        throw new functions.https.HttpsError("invalid-argument", "targetUid required.");
    if (targetUid === uid)
        throw new functions.https.HttpsError("invalid-argument", "Cannot revoke the OWNER.");
    const membershipRef = db.collection("memberships").doc(targetUid);
    await membershipRef.update({ status: "REVOKED" });
    await db.collection(`tenants/${tenantId}/audit_logs`).doc().set({
        action: "REVOKE_EMPLOYEE",
        actorUid: uid,
        actorEmail: email,
        targetTenant: tenantId,
        referenceId: targetUid,
        details: `Permanently revoked employee ${targetUid}`,
        timestamp: admin.firestore.FieldValue.serverTimestamp()
    });
    return { success: true };
});
// ----------------------------------------------------------------------
// STORE SETTINGS
// ----------------------------------------------------------------------
exports.updateStoreSettings = regionalFunctions.https.onCall(async (data, context) => {
    const { uid, email, tenantId, role } = await verifyContext(context);
    if (role !== "OWNER" && role !== "MANAGER") {
        throw new functions.https.HttpsError("permission-denied", "Only OWNER or MANAGER can update store settings.");
    }
    const { storeName, legalName, phone, email: storeEmail, address, gstin, invoicePrefix, taxRate, lowStockThreshold } = data;
    await db.collection(`tenants/${tenantId}/settings`).doc("store").set({
        storeName: storeName || "",
        legalName: legalName || "",
        phone: phone || "",
        email: storeEmail || "",
        address: address || "",
        gstin: gstin || "",
        invoicePrefix: invoicePrefix || "INV",
        taxRate: taxRate || 12.0,
        lowStockThreshold: lowStockThreshold || 10
    }, { merge: true });
    // Also sync tenant header name
    if (storeName) {
        await db.collection("tenants").doc(tenantId).update({ name: storeName });
    }
    await db.collection(`tenants/${tenantId}/audit_logs`).doc().set({
        action: "UPDATE_STORE_SETTINGS",
        actorUid: uid,
        actorEmail: email,
        targetTenant: tenantId,
        details: `Updated store profile and billing parameters`,
        timestamp: admin.firestore.FieldValue.serverTimestamp()
    });
    return { success: true };
});
// ----------------------------------------------------------------------
// PLATFORM ADMIN FUNCTIONS
// ----------------------------------------------------------------------
exports.fetchAdminStats = regionalFunctions.https.onCall(async (data, context) => {
    await verifyPlatformAdmin(context);
    const tenantsSnap = await db.collection("tenants").get();
    const membershipsSnap = await db.collection("memberships").get();
    let totalPharmacies = tenantsSnap.size;
    let activePharmacies = 0;
    let suspendedPharmacies = 0;
    tenantsSnap.docs.forEach(doc => {
        if (doc.data().status === "ACTIVE")
            activePharmacies++;
        else if (doc.data().status === "SUSPENDED")
            suspendedPharmacies++;
    });
    return {
        totalPharmacies,
        activePharmacies,
        suspendedPharmacies,
        totalUsers: membershipsSnap.size
    };
});
exports.fetchAdminPharmacies = regionalFunctions.https.onCall(async (data, context) => {
    await verifyPlatformAdmin(context);
    const tenantsSnap = await db.collection("tenants").get();
    const membershipsSnap = await db.collection("memberships").get();
    const pharmacies = tenantsSnap.docs.map(doc => {
        const data = doc.data();
        const tenantMembers = membershipsSnap.docs.filter(m => m.data().tenantId === doc.id);
        const owner = tenantMembers.find(m => m.data().role === "OWNER");
        return {
            tenantId: doc.id,
            name: data.name || "Unnamed Pharmacy",
            legalName: data.legalName || "",
            status: data.status || "ACTIVE",
            ownerEmail: owner ? owner.data().email : data.email || "No Owner",
            userCount: tenantMembers.length,
            createdAt: data.createdAt ? (data.createdAt.toMillis ? data.createdAt.toMillis() : Date.now()) : Date.now()
        };
    });
    return { pharmacies };
});
exports.suspendTenant = regionalFunctions.https.onCall(async (data, context) => {
    const adminUid = await verifyPlatformAdmin(context);
    const { tenantId } = data;
    if (!tenantId)
        throw new functions.https.HttpsError("invalid-argument", "tenantId required.");
    await db.collection("tenants").doc(tenantId).update({
        status: "SUSPENDED"
    });
    await db.collection("audit_logs").doc().set({
        action: "SUSPEND_TENANT",
        actorUid: adminUid,
        targetTenant: tenantId,
        timestamp: admin.firestore.FieldValue.serverTimestamp()
    });
    return { success: true };
});
exports.reactivateTenant = regionalFunctions.https.onCall(async (data, context) => {
    const adminUid = await verifyPlatformAdmin(context);
    const { tenantId } = data;
    if (!tenantId)
        throw new functions.https.HttpsError("invalid-argument", "tenantId required.");
    await db.collection("tenants").doc(tenantId).update({
        status: "ACTIVE"
    });
    await db.collection("audit_logs").doc().set({
        action: "REACTIVATE_TENANT",
        actorUid: adminUid,
        targetTenant: tenantId,
        timestamp: admin.firestore.FieldValue.serverTimestamp()
    });
    return { success: true };
});
//# sourceMappingURL=index.js.map