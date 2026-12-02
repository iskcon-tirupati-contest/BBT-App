package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import java.util.UUID

private class ApiError(val status:Int): Exception("Server rejected request (HTTP $status)")
private suspend fun request(path:String, token:String="", body:JSONObject?=null):String = withContext(Dispatchers.IO) {
    val c=URL("https://api.krishnacontest.org"+path).openConnection() as HttpsURLConnection
    try {
        c.connectTimeout=15000; c.readTimeout=15000; c.instanceFollowRedirects=false
        if(token.isNotEmpty()) c.setRequestProperty("Authorization","Bearer "+token)
        if(body!=null){c.requestMethod="POST";c.doOutput=true;c.setRequestProperty("Content-Type","application/json");c.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))}}
        val status=c.responseCode
        if(status !in 200..299) throw ApiError(status)
        c.inputStream.bufferedReader().use{it.readText()}
    } finally {c.disconnect()}
}
private fun rows(s:String):List<JSONObject>{val a=JSONArray(s);return (0 until a.length()).map{a.getJSONObject(it)}}
@Composable
fun LiveScreen(){
    val context=LocalContext.current
    val prefs=remember{context.getSharedPreferences("live_pending",0)}
    val scope=rememberCoroutineScope()
    var username by remember{mutableStateOf("")}
    var password by remember{mutableStateOf("")}
    var token by remember{mutableStateOf("")}
    var actor by remember{mutableStateOf("")}
    var role by remember{mutableStateOf("")}
    var locations by remember{mutableStateOf(emptyList<JSONObject>())}
    var stock by remember{mutableStateOf(emptyList<JSONObject>())}
    var transfers by remember{mutableStateOf(emptyList<JSONObject>())}
    var books by remember{mutableStateOf(emptyList<JSONObject>())}
    var shifts by remember{mutableStateOf(emptyList<JSONObject>())}
    var qrs by remember{mutableStateOf(emptyList<JSONObject>())}
    var qr by remember{mutableStateOf("")}
    var confirmSale by remember{mutableStateOf(false)}
    var search by remember{mutableStateOf("")}
    var stall by remember{mutableStateOf("")}
    var selected by remember{mutableStateOf("")}
    var amount by remember{mutableStateOf("1")}
    var payment by remember{mutableStateOf("cash")}
    var message by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    var pending by remember{mutableStateOf(prefs.getString("body","") ?: "")}
    suspend fun refresh(){
        locations=rows(request("/locations",token))
        stock=rows(request("/stock",token))
        transfers=rows(request("/transfers",token))
        books=rows(request("/books",token))
        shifts=rows(request("/shifts",token))
        qrs=rows(request("/payment-qr-codes",token))
    }
    fun run(action:suspend ()->Unit){
        if(busy)return
        busy=true;message=""
        scope.launch{try{action()}catch(e:Exception){message=e.message ?: "Connection failed"}finally{busy=false}}
    }
    suspend fun submit(path:String,body:JSONObject){
        if(pending.isNotEmpty())throw IllegalStateException("Resolve pending transaction first")
        val saved=JSONObject().put("path",path).put("actor",actor).put("payload",body)
        if(!prefs.edit().putString("body",saved.toString()).commit())throw IllegalStateException("Unable to save request")
        pending=saved.toString()
        val result=request(path,token,body)
        if(!prefs.edit().remove("body").commit())throw IllegalStateException("Request accepted; retry safely")
        pending="";val response=JSONObject(result);message="Recorded successfully: "+response.optString("id")+(if(response.has("totalPaise"))" • ₹"+(response.optLong("totalPaise")/100.0) else "")
        refresh()
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        Text("BBT Inventory",style=MaterialTheme.typography.headlineMedium)
        Text("Live • Internet required")
        if(token.isEmpty()){
            OutlinedTextField(username,{username=it},label={Text("Username")},singleLine=true)
            OutlinedTextField(password,{password=it},label={Text("Password")},visualTransformation=PasswordVisualTransformation(),singleLine=true)
            Button(enabled=!busy,onClick={run{
                val r=JSONObject(request("/auth/login",body=JSONObject().put("username",username).put("password",password)))
                token=r.getString("token");actor=r.getString("id");role=r.getString("role");password="";refresh()
            }}){Text("Login")}
        }else{
            Text("Role: "+role)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Button(enabled=!busy,onClick={run{refresh()}}){Text("Refresh")}
                OutlinedButton(enabled=!busy,onClick={run{request("/auth/logout",token,JSONObject());token="";actor="";stall="";selected="";stock=emptyList();locations=emptyList();transfers=emptyList();books=emptyList()}}){Text("Logout")}
            }
            if(pending.isNotEmpty()){
                Text("Unresolved transaction. Do not record it again as a new sale.")
                Button(enabled=!busy,onClick={run{
                    val p=JSONObject(pending)
                    if(p.getString("actor")!=actor)throw IllegalStateException("Original employee must log in")
                    request(p.getString("path"),token,p.getJSONObject("payload"))
                    if(!prefs.edit().remove("body").commit())throw IllegalStateException("Unable to clear request")
                    pending="";message="Transaction confirmed";refresh()
                }}){Text("Retry same transaction")}
                OutlinedButton(enabled=!busy,onClick={run{val p=JSONObject(pending);if(p.getString("actor")!=actor)throw IllegalStateException("Original employee required");try{request(p.getString("path"),token,p.getJSONObject("payload"));message="Transaction confirmed"}catch(e:ApiError){if(e.status!=409&&e.status!=400)throw e;message="Server rejected transaction; contact manager if uncertain"};if(!prefs.edit().remove("body").commit())throw IllegalStateException("Unable to clear request");pending="";refresh()}}){Text("Resolve rejected request")}
            }
            Text("Select stall",style=MaterialTheme.typography.titleMedium)
            locations.filter{it.optString("kind")=="stall"}.forEach{l->
                OutlinedButton(enabled=!busy,onClick={stall=l.getString("id");selected="";qr="";search=""}){Text((if(stall==l.optString("id"))"✓ " else "")+l.optString("name"))}
            }
            if(stall.isNotEmpty()){
                val shift=shifts.firstOrNull{it.optString("location_id")==stall&&it.optString("status")=="open"}
                val members=shift?.optJSONArray("member_ids")
                val assigned=members!=null&&(0 until members.length()).any{members.optString(it)==actor}
                Text(if(shift==null)"No open shift" else if(!assigned)"You are not assigned to this shift" else "Active shift • "+shift.optString("business_date"))
                OutlinedTextField(search,{search=it;selected=""},label={Text("Search title, language or SKU")},singleLine=true,modifier=Modifier.fillMaxWidth())
                if(search.isNotEmpty()) TextButton(onClick={search="";selected=""}){Text("Clear search / show all books")}
                Text("Available stock",style=MaterialTheme.typography.titleMedium)
                stock.filter{it.optString("location_id")==stall && (search.isBlank()||listOf("title","language","sku").any{k->it.optString(k).contains(search,true)})}.forEach{b->
                    val id=b.getString("book_id")
                    OutlinedButton(enabled=!busy&&b.optInt("quantity")>0,onClick={selected=id;amount="1"}){Text((if(selected==id)"✓ " else "")+b.optString("title")+" • "+b.optString("language")+" • "+b.optInt("quantity")+" • Base ₹"+(b.optInt("price_paise")/100.0))}
                }
                if(selected.isNotEmpty()&&assigned&&shift!=null&&role in listOf("seller","stall_manager")){
                    Text("Selected: "+(stock.firstOrNull{it.optString("location_id")==stall&&it.optString("book_id")==selected}?.optString("title")?:""),style=MaterialTheme.typography.titleMedium)
                    OutlinedTextField(amount,{amount=it},label={Text("Quantity")},singleLine=true)
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        FilterChip(selected=payment=="cash",onClick={payment="cash"},label={Text("Cash")})
                        FilterChip(selected=payment=="upi",onClick={payment="upi"},label={Text("UPI")})
                    }
                    val validQrs=qrs.filter{it.optString("location_id")==stall&&it.optString("purpose")=="books"}
                    if(payment=="upi"){
                        Text("Select collection QR")
                        validQrs.forEach{code->OutlinedButton(enabled=!busy,onClick={qr=code.optString("id")}){Text((if(qr==code.optString("id"))"✓ " else "")+code.optString("qr_identifier"))}}
                    }
                    val chosen=stock.firstOrNull{it.optString("location_id")==stall&&it.optString("book_id")==selected}
                    val quantity=amount.toIntOrNull()?:0
                    Button(enabled=!busy&&pending.isEmpty()&&quantity>0&&quantity<=(chosen?.optInt("quantity")?:0)&&(payment=="cash"||validQrs.any{it.optString("id")==qr}),onClick={confirmSale=true}){Text("Record sale")}
                    if(confirmSale){
                        AlertDialog(onDismissRequest={confirmSale=false},title={Text("Confirm sale")},text={Text((chosen?.optString("title")?:"")+" • "+quantity+" copies • "+payment.uppercase()+". Final price is calculated by server.")},confirmButton={Button(onClick={confirmSale=false;run{
                            val body=JSONObject().put("requestId",UUID.randomUUID().toString()).put("locationId",stall).put("shiftId",shift.getString("id")).put("paymentMethod",payment).put("lines",JSONArray().put(JSONObject().put("bookId",selected).put("quantity",quantity)))
                            if(payment=="upi")body.put("qrCodeId",qr)
                            submit("/sales",body)
                            selected="";search="";amount="1";qr=""
                        }}){Text("Confirm")}},dismissButton={TextButton(onClick={confirmSale=false}){Text("Cancel")}})
                    }
                }
                Text("Incoming transfers",style=MaterialTheme.typography.titleMedium)
                transfers.filter{it.optString("destination_id")==stall&&it.optInt("dispatched")>it.optInt("received")}.forEach{t->
                    val remaining=t.optInt("dispatched")-t.optInt("received")
                    val title=books.firstOrNull{it.optString("id")==t.optString("book_id")}?.optString("title")?:t.optString("book_id")
                    var received by remember(t.optString("id"),t.optString("book_id")){mutableStateOf(remaining.toString())}
                    Text(title+" • Pending: "+remaining)
                    OutlinedTextField(received,{received=it},label={Text("Quantity received")},singleLine=true)
                    Button(enabled=!busy&&pending.isEmpty()&&role in listOf("seller","stall_manager","super_admin"),onClick={run{
                        val q=received.toIntOrNull()?.takeIf{it in 1..remaining}?:throw IllegalArgumentException("Invalid receipt quantity")
                        submit("/transfers/receive",JSONObject().put("requestId",UUID.randomUUID().toString()).put("transferId",t.getString("id")).put("bookId",t.getString("book_id")).put("quantity",q))
                    }}){Text("Confirm receipt")}
                }
            }
        }
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(message.isNotEmpty())Text(message)
    }
}
