package com.iskcon.bbt.ui.screens.live

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject

data class CartLine(
    val bookId: String,
    val title: String,
    val language: String,
    /** Normal (minimum) price, and the maximum price (0 = this title has one price). */
    val minPaise: Int,
    val maxPaise: Int,
    val stockQty: Int,
    val quantity: Int,
    val useMax: Boolean = false
) {
    val hasRange: Boolean get() = maxPaise > minPaise
    /** What the customer pays per copy. */
    val pricePaise: Int get() = if (useMax && hasRange) maxPaise else minPaise
    /** Extra paid on this line by choosing the maximum price. */
    val extraPaise: Long get() = (pricePaise - minPaise).toLong() * quantity
}

/** Everything in the cart, kept with a sale that was just saved so that Undo can bring it back. */
class CartSnapshot(s: LiveSession) {
    val lines = s.cart.toList()
    val offers = s.offers.toList()
    val name = s.customerName
    val phone = s.customerPhone
    val discount = s.discountPaise
    val discountPct = s.discountPct
    val reason = s.discountReason
}

/** The last sale, for the green strip: [requestId] is empty when the server recorded it at once (Online). */
data class SavedSale(
    val requestId: String,
    val totalPaise: Long,
    /** Cash the customer hands over (0 = none), for the change hint. */
    val cashPaise: Long,
    val how: String,
    val cart: CartSnapshot,
    /** Known once the server has recorded the sale; the receipt needs it. */
    val saleId: String? = null,
    val at: Long = android.os.SystemClock.elapsedRealtime()
)

/** The order of the tiles, kept still while people sell: [inStock] = titles that were there when it was made. */
class SellOrder(val key: String, val ids: List<String>, val inStock: Set<String>)

/** Me = My page; Reports opens from it. */
enum class LiveTab { Sell, Bills, Stock, Me, Reports }

enum class AdminTab { Home, Stock, Staff, Shifts, Books, Stalls, Reports, Profile, Payroll, Orders, Purchases }

enum class InventorySection(val label: String) {
    Stock("Stock"), Stalls("Stalls"), Receive("Receive"), Dispatch("Dispatch"), Challans("Challans"), Counts("Counts"), Changes("Changes"), Ledger("Ledger"), Barcodes("Barcodes")
}

enum class ReportsSection { Performance, Incentives }

class LiveSession {
    var token by mutableStateOf("")
    var actorId by mutableStateOf("")
    var username by mutableStateOf("")
    var displayName by mutableStateOf("")
    var role by mutableStateOf("")
    /** The job itself. [role] is "super_admin" for a manager who was given full access. */
    var realRole by mutableStateOf("")
    var employeeCode by mutableStateOf("")

    var stallId by mutableStateOf("")
    var message by mutableStateOf("")
    var busy by mutableStateOf(false)
    var pending by mutableStateOf("")
    /** True while [pending] is on its way: only when it ends without an answer is it "didn't reach the server". */
    var sending by mutableStateOf(false)
    var selectedTab by mutableStateOf(LiveTab.Sell)
    var saved by mutableStateOf<SavedSale?>(null)
    var sellOrder: SellOrder? = null
    var adminTab by mutableStateOf(AdminTab.Home)
    /** True while a full-screen admin page (e.g. one stall's allocation) is open: the bottom bar hides. */
    var adminFullScreen by mutableStateOf(false)

    var locations by mutableStateOf(emptyList<JSONObject>())
    var stock by mutableStateOf(emptyList<JSONObject>())
    var transfers by mutableStateOf(emptyList<JSONObject>())
    var books by mutableStateOf(emptyList<JSONObject>())
    var shifts by mutableStateOf(emptyList<JSONObject>())
    var qrs by mutableStateOf(emptyList<JSONObject>())
    var staff by mutableStateOf(emptyList<JSONObject>())
    var overview by mutableStateOf<JSONObject?>(null)
    var dashboard by mutableStateOf<JSONObject?>(null)
    var incentiveEstimate by mutableStateOf<JSONObject?>(null)
    /** /payroll/me: this month's sales credit, threshold progress, incentive and salary. */
    var payrollMe by mutableStateOf<JSONObject?>(null)
    /** /attendance/me: my shifts today with Open / Close state. */
    var attendance by mutableStateOf<JSONObject?>(null)
    /** Server clock minus phone clock, so buttons unlock on server time even if the phone clock is changed. */
    var serverOffsetMs by mutableStateOf(0L)
    /** Open / Close Shift camera in progress (full-screen overlay). */
    var attendanceAction by mutableStateOf<AttendanceAction?>(null)
    var incentives by mutableStateOf(emptyList<JSONObject>())
    var mySales by mutableStateOf(emptyList<JSONObject>())
    var saleDetail by mutableStateOf<JSONObject?>(null)

    var inventorySection by mutableStateOf(InventorySection.Stock)
    /** Place whose hand-made stock changes are shown; empty = all. */
    var changesPlace by mutableStateOf("")
    /** All active locations (id, name, kind) from /locations/directory, used for transfer destinations. */
    var directory by mutableStateOf(emptyList<JSONObject>())
    var stockCounts by mutableStateOf(emptyList<JSONObject>())
    var countDetail by mutableStateOf<JSONObject?>(null)
    var ledger by mutableStateOf<JSONObject?>(null)
    var razorpayEnabled by mutableStateOf(false)
    /** EMI is hidden until the server switches it on. */
    var emiEnabled by mutableStateOf(false)
    /** Minimum cart total (paise) for bank/card EMI; from /payments/config. */
    var emiMinPaise by mutableStateOf(300_000L)

    /** Sales rung while the network was down, oldest first: {path, actor, payload, at, error?}. Persisted by LiveScreen. */
    val outbox = mutableStateListOf<JSONObject>()
    /** True while the last server call failed for lack of network (showing saved data). */
    var offline by mutableStateOf(false)
    /** Stall managers (and admin) can look up a receipt and take returns. */
    val canTakeReturns: Boolean
        get() = role == "stall_manager" || role == "super_admin"

    val isSuperAdmin: Boolean
        get() = role == "super_admin"

    val cart = mutableStateListOf<CartLine>()
    /** Whole-sale discount on the current cart (paise) and its reason; cleared with the cart. */
    var discountPaise by mutableStateOf(0L)
    var discountReason by mutableStateOf("")
    /** Discount as a percent of the cart (0 = use [discountPaise]), so it follows when books are added. */
    var discountPct by mutableStateOf(0)
    /** Largest discount this person may give, % of the list total (from /payments/config). */
    var discountMaxPct by mutableStateOf(10)

    /** Free items given from the extra paid at maximum prices. */
    val offers = mutableStateListOf<CartLine>()
    var customerName by mutableStateOf("")
    var customerPhone by mutableStateOf("")
    val customerPhoneOk: Boolean
        get() = customerPhone.isEmpty() || Regex("[6-9]\\d{9}").matches(customerPhone)

    /** Extra from maximum prices, how much of it the chosen offers use, and what is still free to give. */
    val offerPoolPaise: Long get() = cart.sumOf { it.extraPaise }
    val offerUsedPaise: Long get() = offers.sumOf { it.minPaise.toLong() * it.quantity }
    val offerLeftPaise: Long get() = offerPoolPaise - offerUsedPaise
    /** Same rule as the server: what is over after free items and any discount is a donation. */
    val donationPaise: Long get() = (offerLeftPaise - cartDiscountPaise).coerceAtLeast(0L)

    fun cartQty(bookId: String): Int = cart.firstOrNull { it.bookId == bookId }?.quantity ?: 0
    fun offerQty(bookId: String): Int = offers.firstOrNull { it.bookId == bookId }?.quantity ?: 0

    /** Adds one free item from a stall stock row. Returns why it can't be added, or null when added. */
    fun addOffer(row: JSONObject): String? {
        val id = row.optString("book_id")
        val title = row.optString("title")
        val price = effectivePricePaise(row)
        val stock = row.optInt("quantity")
        if (price <= 0) return "No price set: $title"
        if (price > offerLeftPaise) return "$title is ${formatRupees(price)}; only ${formatRupees(offerLeftPaise)} left in offers"
        if (cartQty(id) + offerQty(id) + 1 > stock) return "Only $stock in stock: $title"
        val i = offers.indexOfFirst { it.bookId == id }
        if (i >= 0) offers[i] = offers[i].copy(quantity = offers[i].quantity + 1)
        else offers.add(CartLine(id, title, row.optString("language"), price, 0, stock, 1))
        return null
    }

    fun lessOffer(bookId: String) {
        val i = offers.indexOfFirst { it.bookId == bookId }
        if (i < 0) return
        if (offers[i].quantity <= 1) offers.removeAt(i) else offers[i] = offers[i].copy(quantity = offers[i].quantity - 1)
    }

    /** Takes offers off again when the extra shrinks (book removed, or back to the minimum price). */
    fun trimOffers() {
        while (offers.isNotEmpty() && offerUsedPaise > offerPoolPaise) lessOffer(offers.last().bookId)
    }

    /** Empties the cart and its discount (after a sale, on stall change, on logout). */
    fun clearCart() {
        cart.clear()
        offers.clear()
        customerName = ""
        customerPhone = ""
        discountPaise = 0L
        discountPct = 0
        discountReason = ""
    }

    fun restoreCart(c: CartSnapshot) {
        clearCart()
        cart.addAll(c.lines); offers.addAll(c.offers)
        customerName = c.name; customerPhone = c.phone
        discountPaise = c.discount; discountPct = c.discountPct; discountReason = c.reason
    }

    val stallLocations: List<JSONObject>
        get() = locations.filter { it.optString("kind") == "stall" }

    val openShift: JSONObject?
        get() = shifts.firstOrNull {
            it.optString("location_id") == stallId && it.optString("status") == "open"
        }

    val assignedToShift: Boolean
        get() {
            val members = openShift?.optJSONArray("member_ids") ?: return false
            return jsonArrayIds(members).contains(actorId)
        }

    /** False when this shift uses Open Shift and I have not opened it yet (the server refuses my sales then). */
    val openedMyShift: Boolean
        get() {
            val id = openShift?.optString("id") ?: return true
            val list = attendance?.optJSONArray("shifts") ?: return true
            val mine = (0 until list.length()).mapNotNull { list.optJSONObject(it) }.firstOrNull { it.optString("shiftId") == id } ?: return true
            return mine.optString("checkinAt").let { it.isNotBlank() && it != "null" }
        }

    /** My line in /attendance/me for the shift that is open at this stall. */
    val myOpenShift: JSONObject?
        get() {
            val id = openShift?.optString("id") ?: return null
            val list = attendance?.optJSONArray("shifts") ?: return null
            return (0 until list.length()).mapNotNull { list.optJSONObject(it) }.firstOrNull { it.optString("shiftId") == id }
        }

    /** 11:59 PM has passed on my open shift: the server closes it, so selling stops here too. */
    var shiftDayOver by mutableStateOf(false)

    /** When I closed my own shift ("2:44 PM"), or null. The stall may still be open for the others. */
    val closedMyShiftAt: String?
        get() {
            val id = openShift?.optString("id") ?: return null
            val list = attendance?.optJSONArray("shifts") ?: return null
            val mine = (0 until list.length()).mapNotNull { list.optJSONObject(it) }.firstOrNull { it.optString("shiftId") == id } ?: return null
            return mine.optString("checkoutAt").takeIf { it.isNotBlank() && it != "null" }?.let { clockText(it) }
        }

    /** Sees the staff and puts them on stalls, nothing else. */
    val isAllocator: Boolean
        get() = role == "allocation_manager"

    val isGodownKeeper: Boolean
        get() = role == "godown_manager"

    /** BBT admin: buys books from suppliers (orders, receiving, payments); the super admin approves orders. */
    val isBbtAdmin: Boolean
        get() = role == "bbt_admin"

    /** /purchasing/summary: drafts, pending_approval, to_receive, due_paise… (admin and BBT admin). */
    var purchasing by mutableStateOf<JSONObject?>(null)

    /** /restocks (admin): stalls to pack for the next day, tickets from sellers, packed lately. */
    var restock by mutableStateOf<JSONObject?>(null)
    /** /registrations (admin): people who filled the registration page and wait for approval. */
    var registrations by mutableStateOf(emptyList<JSONObject>())
    /** /extensions?status=pending (admin): workers who ask for more time. */
    var extensions by mutableStateOf(emptyList<JSONObject>())
    /** A report asked for this person's profile in Staff. */
    var openStaffId by mutableStateOf("")
    /** Home asked for Staff to open on its approvals. */
    var showApprovals by mutableStateOf(false)
    /** Home asked for Allocate to open on its Restock view. */
    var showRestock by mutableStateOf(false)
    /** My profile covers the whole screen, for every role. */
    var showMyProfile by mutableStateOf(false)
    /** The list behind the bell, and how many of its messages are new. */
    var showNotifications by mutableStateOf(false)
    var unread by mutableStateOf(0)

    /** Locations this user may act on: every active location for admin, assigned ones otherwise. */
    val workLocations: List<JSONObject>
        get() = if (isSuperAdmin && directory.isNotEmpty()) directory else locations

    fun locationName(id: String): String =
        (directory + locations).firstOrNull { it.optString("id") == id }?.optString("name") ?: "Unknown location"

    fun stockAt(locationId: String, bookId: String): Int =
        stock.firstOrNull { it.optString("location_id") == locationId && it.optString("book_id") == bookId }?.optInt("quantity") ?: 0

    val canSellRole: Boolean
        get() = role in listOf("seller", "stall_manager")

    val shiftUnavailableReason: String?
        get() {
            if (stallId.isEmpty()) return "Select a stall to continue"
            if (openShift == null) return "Open your shift to start selling"
            if (!assignedToShift) return "You are not assigned to this shift"
            if (!openedMyShift) return "Open your shift (photo at the stall) to start selling"
            closedMyShiftAt?.let { return "You closed your shift at $it. You can sell again in your next shift." }
            if (shiftDayOver) return "Yesterday's shift is over"
            if (!canSellRole) return "Your role cannot record sales"
            return null
        }

    val canRecordSale: Boolean
        get() = shiftUnavailableReason == null && pending.isEmpty()

    val stallStock: List<JSONObject>
        get() = stock.filter { it.optString("location_id") == stallId }

    /** List-price total of the cart, before discount. */
    val cartGrossPaise: Long
        get() = cart.sumOf { it.pricePaise.toLong() * it.quantity }

    /** Discount actually applied: never more than the role limit or the total (it shrinks if books are removed). */
    val cartDiscountPaise: Long
        get() = (if (discountPct > 0) cartGrossPaise * discountPct / 10_000 * 100 else discountPaise) // whole rupees: no coins to find
            .coerceIn(0L, minOf(cartGrossPaise * discountMaxPct / 100, maxOf(0L, cartGrossPaise - 1)))

    /** Amount the customer pays: list total minus discount. */
    val cartEstimatePaise: Long
        get() = cartGrossPaise - cartDiscountPaise

    fun clearSessionData() {
        attendance = null
        attendanceAction = null
        shiftDayOver = false
        ShiftPrompts.openLater.clear(); ShiftPrompts.closeLater.clear()
        razorpayEnabled = false
        emiEnabled = false
        emiMinPaise = 300_000L
        offline = false
        token = ""
        actorId = ""
        username = ""
        displayName = ""
        role = ""
        realRole = ""
        employeeCode = ""
        stallId = ""
        locations = emptyList()
        stock = emptyList()
        transfers = emptyList()
        books = emptyList()
        shifts = emptyList()
        qrs = emptyList()
        staff = emptyList()
        overview = null
        dashboard = null
        incentiveEstimate = null
        payrollMe = null
        incentives = emptyList()
        mySales = emptyList()
        saleDetail = null
        directory = emptyList()
        stockCounts = emptyList()
        countDetail = null
        ledger = null
        restock = null
        registrations = emptyList()
        extensions = emptyList()
        showApprovals = false
        clearStaffPhotos()
        showRestock = false
        showMyProfile = false
        showNotifications = false
        unread = 0
        inventorySection = InventorySection.Stock
        changesPlace = ""
        clearCart()
        selectedTab = LiveTab.Sell
        saved = null
        sellOrder = null
        adminTab = AdminTab.Home
        message = ""
    }

    fun applyLogin(response: JSONObject) {
        token = response.getString("token")
        actorId = response.getString("id")
        role = response.optString("role")
        realRole = response.clean("realRole").ifBlank { role }
        username = response.optString("username")
        displayName = response.optString("displayName").ifBlank {
            response.optString("display_name").ifBlank { username }
        }
    }

    fun applyMe(response: JSONObject) {
        actorId = response.optString("id").ifBlank { actorId }
        username = response.optString("username").ifBlank { username }
        displayName = response.optString("displayName").ifBlank {
            response.optString("display_name").ifBlank { displayName }
        }
        role = response.optString("role").ifBlank { role }
        realRole = response.clean("realRole").ifBlank { role }
        employeeCode = response.clean("employeeCode").ifBlank { response.clean("employee_code") }
    }

    fun bookTitle(bookId: String): String =
        books.firstOrNull { it.optString("id") == bookId }?.optString("title")
            ?: stallStock.firstOrNull { it.optString("book_id") == bookId }?.optString("title")
            ?: bookId
}
