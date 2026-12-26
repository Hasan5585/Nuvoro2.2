package ir.daftarhesab.man

import android.app.*
import android.os.Bundle
import android.content.*
import android.provider.ContactsContract
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.content.ContextCompat
import com.yalantis.ucrop.UCrop
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import java.security.SecureRandom
import android.util.Base64

private var GREEN=0; private var BG=0; private var SURFACE=0; private var INK=0; private var MUTED=0; private var PALE=0; private var LINE=0
private var HERO_RED=0; private var HEADER=0; private var HERO_TEXT=0; private var HERO_MUTED=0; private var ON_ACCENT=0
private const val DEEP = 0xFF101B35.toInt()
private const val RED = 0xFFE15B67.toInt()
private var reopenSettings=false
private val PASTELS=intArrayOf(0xFFFFE3EA.toInt(),0xFFE3ECFF.toInt(),0xFFE2F7E7.toInt(),0xFFFFF0D6.toInt())
// 0 = colorful, 1 = minimal bank, 2 = dark
private fun usePalette(style:Int) {
    fun pick(a:Long,b:Long,c:Long)=longArrayOf(a,b,c)[style].toInt()
    GREEN=pick(0xFF14213D,0xFF1F5FD0,0xFF35D9BC); BG=pick(0xFFFFFFFF,0xFFFFFFFF,0xFF0D121C)
    SURFACE=pick(0xFFFFFFFF,0xFFFFFFFF,0xFF182032); INK=pick(0xFF17223B,0xFF17223B,0xFFEEF2FA)
    MUTED=pick(0xFF5B6478,0xFF6F7A8F,0xFF9AA5BB); PALE=pick(0xFFEEF0F6,0xFFEAF1FD,0xFF232D43)
    LINE=pick(0xFFE8EEF0,0xFFE2E7EF,0xFF2A344A); HEADER=pick(0xFFFFFFFF,0xFFFFFFFF,0xFF0D121C)
    HERO_TEXT=pick(0xFF17223B,0xFF17223B,0xFF35D9BC); HERO_MUTED=pick(0xFF5B6478,0xFF6F7A8F,0xFF9AA5BB)
    HERO_RED=pick(0xFFB42318,0xFFC93C4A,0xFFFF8A93); ON_ACCENT=pick(0xFFFFFFFF,0xFFFFFFFF,0xFF0D121C)
}

class Store(private val appContext: Context) : SQLiteOpenHelper(appContext, "daftar_hesab.db", null, 12) {
    private fun cardKey(): SecretKey {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("daftar_card_aes_v1",null) as? SecretKey)?.let { return it }
        val gen=KeyGenerator.getInstance("AES","AndroidKeyStore")
        gen.init(android.security.keystore.KeyGenParameterSpec.Builder("daftar_card_aes_v1",android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT).setBlockModes("GCM").setEncryptionPaddings("NoPadding").setRandomizedEncryptionRequired(true).build())
        return gen.generateKey()
    }
    private fun protect(value:String):String {
        if(value.isEmpty() || value.startsWith("enc:v1:")) return value
        val cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE,cardKey())
        val payload=byteArrayOf(cipher.iv.size.toByte())+cipher.iv+cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return "enc:v1:"+Base64.encodeToString(payload,Base64.NO_WRAP)
    }
    private fun reveal(value:String):String {
        if(!value.startsWith("enc:v1:")) return value
        return try { val raw=Base64.decode(value.removePrefix("enc:v1:"),Base64.NO_WRAP); val n=raw[0].toInt() and 255; val iv=raw.copyOfRange(1,1+n); val data=raw.copyOfRange(1+n,raw.size); val cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.DECRYPT_MODE,cardKey(),GCMParameterSpec(128,iv)); String(cipher.doFinal(data),Charsets.UTF_8) } catch(e:Exception) { "[اطلاعات رمزگذاری‌شده قابل‌خواندن نیست]" }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE people(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, phone TEXT DEFAULT '', photo_uri TEXT DEFAULT NULL)")
        db.execSQL("CREATE TABLE tx(id INTEGER PRIMARY KEY AUTOINCREMENT, person_id INTEGER, amount INTEGER NOT NULL, kind TEXT NOT NULL, note TEXT, created TEXT DEFAULT CURRENT_TIMESTAMP, entry_id INTEGER)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_tx_entry ON tx(entry_id)")
        createFinanceTables(db)
        createDueTable(db)
        createBankCardTable(db)
        createBudgetTables(db)
        createRecurringTable(db)
        createStage9Tables(db)
    }
    private fun createDueTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS dues(id INTEGER PRIMARY KEY AUTOINCREMENT, person_id INTEGER NOT NULL, direction TEXT NOT NULL, amount INTEGER NOT NULL CHECK(amount > 0), paid INTEGER NOT NULL DEFAULT 0 CHECK(paid >= 0), due_date TEXT NOT NULL DEFAULT '', note TEXT NOT NULL DEFAULT '', created TEXT DEFAULT CURRENT_TIMESTAMP, FOREIGN KEY(person_id) REFERENCES people(id))")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_dues_person ON dues(person_id)")
    }
    private fun createFinanceTables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS accounts(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, type TEXT NOT NULL, opening_balance INTEGER NOT NULL DEFAULT 0, created TEXT DEFAULT CURRENT_TIMESTAMP)")
        db.execSQL("CREATE TABLE IF NOT EXISTS entries(id INTEGER PRIMARY KEY AUTOINCREMENT, account_id INTEGER NOT NULL, target_account_id INTEGER, amount INTEGER NOT NULL CHECK(amount > 0), kind TEXT NOT NULL, category TEXT NOT NULL DEFAULT '', note TEXT NOT NULL DEFAULT '', created TEXT DEFAULT CURRENT_TIMESTAMP, due_id INTEGER, FOREIGN KEY(account_id) REFERENCES accounts(id), FOREIGN KEY(target_account_id) REFERENCES accounts(id))")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_entries_account ON entries(account_id)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_entries_created ON entries(created)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_entries_due ON entries(due_id)")
        db.execSQL("INSERT INTO accounts(name,type,opening_balance) SELECT 'کیف پول نقدی','نقدی',0 WHERE NOT EXISTS(SELECT 1 FROM accounts)")
    }
    private fun createBudgetTables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS budgets(id INTEGER PRIMARY KEY AUTOINCREMENT, period_type TEXT NOT NULL, period_key TEXT NOT NULL, category TEXT NOT NULL DEFAULT '', amount_limit INTEGER NOT NULL CHECK(amount_limit > 0), created TEXT DEFAULT CURRENT_TIMESTAMP, UNIQUE(period_type,period_key,category))")
        db.execSQL("CREATE TABLE IF NOT EXISTS savings_goals(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, target_amount INTEGER NOT NULL CHECK(target_amount > 0), saved_amount INTEGER NOT NULL DEFAULT 0 CHECK(saved_amount >= 0), target_date TEXT NOT NULL DEFAULT '', created TEXT DEFAULT CURRENT_TIMESTAMP)")
    }
    private fun createStage9Tables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS categories(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE, kind TEXT NOT NULL DEFAULT 'both', created TEXT DEFAULT CURRENT_TIMESTAMP)")
        db.execSQL("CREATE TABLE IF NOT EXISTS checks(id INTEGER PRIMARY KEY AUTOINCREMENT, check_number TEXT NOT NULL DEFAULT '', direction TEXT NOT NULL, person TEXT NOT NULL DEFAULT '', bank TEXT NOT NULL DEFAULT '', amount INTEGER NOT NULL CHECK(amount > 0), issue_date TEXT NOT NULL DEFAULT '', due_date TEXT NOT NULL DEFAULT '', status TEXT NOT NULL DEFAULT 'در انتظار', note TEXT NOT NULL DEFAULT '', created TEXT DEFAULT CURRENT_TIMESTAMP)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_checks_due ON checks(status,due_date)")
        db.execSQL("CREATE TABLE IF NOT EXISTS entry_attachments(id INTEGER PRIMARY KEY AUTOINCREMENT, entry_id INTEGER NOT NULL, uri TEXT NOT NULL, display_name TEXT NOT NULL DEFAULT '', created TEXT DEFAULT CURRENT_TIMESTAMP, FOREIGN KEY(entry_id) REFERENCES entries(id) ON DELETE CASCADE)")
        listOf("خوراک", "حمل‌ونقل", "مسکن", "درمان", "خرید", "حقوق", "قبض و خدمات", "تسویه اشخاص", "سایر").forEach { db.execSQL("INSERT OR IGNORE INTO categories(name,kind) VALUES(?,'both')", arrayOf(it)) }
    }
    data class CheckRow(val id:Long,val number:String,val direction:String,val person:String,val bank:String,val amount:Long,val issueDate:String,val dueDate:String,val status:String,val note:String)
    fun categories():List<String> = readableDatabase.rawQuery("SELECT name FROM categories ORDER BY name",null).use { c -> val a=mutableListOf<String>(); while(c.moveToNext()) a.add(c.getString(0)); a }
    fun saveCategory(name:String) { require(name.isNotBlank()); writableDatabase.execSQL("INSERT OR IGNORE INTO categories(name,kind) VALUES(?,'both')",arrayOf(name.trim())) }
    fun deleteCategory(name:String) { writableDatabase.delete("categories","name=?",arrayOf(name)) }
    fun checks():List<CheckRow> { val a=mutableListOf<CheckRow>(); readableDatabase.rawQuery("SELECT id,check_number,direction,person,bank,amount,issue_date,due_date,status,note FROM checks ORDER BY due_date,id DESC",null).use { c -> while(c.moveToNext()) a.add(CheckRow(c.getLong(0),c.getString(1),c.getString(2),c.getString(3),c.getString(4),c.getLong(5),c.getString(6),c.getString(7),c.getString(8),c.getString(9))) }; return a }
    fun addCheck(number:String,direction:String,person:String,bank:String,amount:Long,issue:String,due:String,note:String) { require(amount>0); writableDatabase.execSQL("INSERT INTO checks(check_number,direction,person,bank,amount,issue_date,due_date,note) VALUES(?,?,?,?,?,?,?,?)",arrayOf(number,direction,person,bank,amount,issue,due,note)) }
    fun updateCheckStatus(id:Long,status:String) { writableDatabase.execSQL("UPDATE checks SET status=? WHERE id=?",arrayOf(status,id)) }
    fun deleteCheck(id:Long) { writableDatabase.delete("checks","id=?",arrayOf(id.toString())) }
    fun attach(entryId:Long,uri:String,name:String) { writableDatabase.execSQL("INSERT INTO entry_attachments(entry_id,uri,display_name) VALUES(?,?,?)",arrayOf(entryId,uri,name)) }
    fun attachments(entryId:Long):List<Pair<String,String>> { val a=mutableListOf<Pair<String,String>>(); readableDatabase.rawQuery("SELECT uri,display_name FROM entry_attachments WHERE entry_id=?",arrayOf(entryId.toString())).use { c -> while(c.moveToNext()) a.add(c.getString(0) to c.getString(1)) }; return a }
    fun addEntriesBulk(from:Long,to:Long,amount:Long,category:String,note:String,count:Int) { require(from!=to && amount>0 && count in 1..100); val db=writableDatabase; db.beginTransaction(); try { repeat(count) { db.execSQL("INSERT INTO entries(account_id,target_account_id,amount,kind,category,note) VALUES(?,?,?,'انتقال',?,?)",arrayOf(from,to,amount,category,note)) }; db.setTransactionSuccessful() } finally { db.endTransaction() } }
    fun settleDuesBulk(ids:List<Long>,accountId:Long,amountEach:Long,note:String) {
        require(ids.isNotEmpty() && amountEach>0)
        val db=writableDatabase
        db.beginTransaction()
        try {
            ids.forEach { id ->
                val row=db.rawQuery("SELECT person_id,direction,amount,paid FROM dues WHERE id=?",arrayOf(id.toString())).use { c ->
                    if(!c.moveToFirst()) null else longArrayOf(c.getLong(0),if(c.getString(1)=="طلب از شخص") 1L else 0L,c.getLong(2),c.getLong(3))
                } ?: error("تعهد $id پیدا نشد")
                require(amountEach<=row[2]-row[3]) { "مبلغ تسویه از مانده تعهد بیشتر است" }
                val isReceivable=row[1]==1L
                insertSettlement(db,id,row[0],accountId,amountEach,isReceivable,note,"تسویه گروهی")
                val changed=db.compileStatement("UPDATE dues SET paid=paid+? WHERE id=? AND paid+?<=amount").apply {
                    bindLong(1,amountEach); bindLong(2,id); bindLong(3,amountEach)
                }.executeUpdateDelete()
                check(changed==1) { "به‌روزرسانی مانده تعهد ناموفق بود" }
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    fun searchEntries(query:String,kind:String,category:String,from:String,to:String):List<EntryRow> { val clauses=mutableListOf<String>(); val args=mutableListOf<String>(); if(query.isNotBlank()){clauses.add("(e.note LIKE ? OR e.category LIKE ? OR a.name LIKE ?)"); val q="%$query%"; args.add(q);args.add(q);args.add(q)}; if(kind!="همه"){clauses.add("e.kind=?");args.add(kind)}; if(category.isNotBlank()&&category!="همه"){clauses.add("e.category=?");args.add(category)}; if(from.isNotBlank()){clauses.add("date(e.created,'localtime')>=date(?)");args.add(from)}; if(to.isNotBlank()){clauses.add("date(e.created,'localtime')<=date(?)");args.add(to)}; val where=if(clauses.isEmpty()) "" else " WHERE "+clauses.joinToString(" AND "); val out=mutableListOf<EntryRow>(); readableDatabase.rawQuery("SELECT e.id,e.account_id,e.target_account_id,a.name,e.amount,e.kind,e.category,e.note,e.created,e.due_id FROM entries e JOIN accounts a ON a.id=e.account_id$where ORDER BY e.created DESC,e.id DESC",args.toTypedArray().takeIf{it.isNotEmpty()}).use{c->while(c.moveToNext())out.add(EntryRow(c.getLong(0),c.getLong(1),if(c.isNull(2))null else c.getLong(2),c.getString(3),c.getLong(4),c.getString(5),c.getString(6),c.getString(7),c.getString(8),if(c.isNull(9)) null else c.getLong(9)))}; return out }
    private fun createRecurringTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS recurring_payments(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, account_id INTEGER NOT NULL, amount INTEGER NOT NULL CHECK(amount > 0), kind TEXT NOT NULL, category TEXT NOT NULL DEFAULT '', interval_months INTEGER NOT NULL DEFAULT 1 CHECK(interval_months > 0), next_date TEXT NOT NULL, note TEXT NOT NULL DEFAULT '', active INTEGER NOT NULL DEFAULT 1, created TEXT DEFAULT CURRENT_TIMESTAMP, FOREIGN KEY(account_id) REFERENCES accounts(id))")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_recurring_next ON recurring_payments(active,next_date)")
    }
    data class RecurringRow(val id:Long,val title:String,val accountId:Long,val accountName:String,val amount:Long,val kind:String,val category:String,val intervalMonths:Int,val nextDate:String,val note:String,val active:Boolean)
    fun recurringPayments():List<RecurringRow> {
        val out=mutableListOf<RecurringRow>()
        readableDatabase.rawQuery("SELECT r.id,r.title,r.account_id,COALESCE(a.name,''),r.amount,r.kind,r.category,r.interval_months,r.next_date,r.note,r.active FROM recurring_payments r LEFT JOIN accounts a ON a.id=r.account_id ORDER BY r.active DESC,r.next_date",null).use { c -> while(c.moveToNext()) out.add(RecurringRow(c.getLong(0),c.getString(1),c.getLong(2),c.getString(3),c.getLong(4),c.getString(5),c.getString(6),c.getInt(7),c.getString(8),c.getString(9),c.getInt(10)==1)) }
        return out
    }
    fun addRecurring(title:String,accountId:Long,amount:Long,kind:String,category:String,months:Int,nextDate:String,note:String) {
        require(title.isNotBlank() && amount>0 && months>0 && nextDate.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
        writableDatabase.execSQL("INSERT INTO recurring_payments(title,account_id,amount,kind,category,interval_months,next_date,note) VALUES(?,?,?,?,?,?,?,?)",arrayOf(title,accountId,amount,kind,category,months,nextDate,note))
    }
    fun processRecurring(id:Long) {
        val db=writableDatabase; db.beginTransaction()
        try {
            val row=recurringPayments().firstOrNull{it.id==id && it.active} ?: throw IllegalArgumentException("پرداخت تکرارشونده فعال نیست")
            db.execSQL("INSERT INTO entries(account_id,amount,kind,category,note,created) VALUES(?,?,?,?,?,?)",arrayOf(row.accountId,row.amount,row.kind,row.category,if(row.note.isBlank()) "تکرارشونده: ${row.title}" else "تکرارشونده: ${row.title} - ${row.note}",row.nextDate+" 09:00:00"))
            val parts=row.nextDate.split("-").map{it.toInt()}; val cal=java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")); cal.clear(); cal.set(parts[0],parts[1]-1,parts[2]); cal.add(java.util.Calendar.MONTH,row.intervalMonths)
            val next=java.text.SimpleDateFormat("yyyy-MM-dd",Locale.US).apply{timeZone=java.util.TimeZone.getTimeZone("UTC")}.format(cal.time)
            db.execSQL("UPDATE recurring_payments SET next_date=? WHERE id=?",arrayOf(next,id)); db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    fun deleteRecurring(id:Long) { writableDatabase.delete("recurring_payments","id=?",arrayOf(id.toString())) }
    data class BudgetRow(val id:Long,val periodType:String,val periodKey:String,val category:String,val limit:Long,val spent:Long)
    data class GoalRow(val id:Long,val name:String,val target:Long,val saved:Long,val targetDate:String)
    fun budgets(periodType:String,periodKey:String):List<BudgetRow> {
        val out=mutableListOf<BudgetRow>()
        readableDatabase.rawQuery("SELECT b.id,b.period_type,b.period_key,b.category,b.amount_limit,COALESCE((SELECT SUM(e.amount) FROM entries e WHERE e.kind='هزینه' AND (b.category='' OR e.category=b.category) AND substr(datetime(e.created,'localtime'),1,?)=b.period_key),0) FROM budgets b WHERE b.period_type=? AND b.period_key=? ORDER BY CASE WHEN b.category='' THEN 0 ELSE 1 END,b.category",arrayOf(if(periodType=="monthly") "7" else "4",periodType,periodKey)).use { c -> while(c.moveToNext()) out.add(BudgetRow(c.getLong(0),c.getString(1),c.getString(2),c.getString(3),c.getLong(4),c.getLong(5))) }
        return out
    }
    fun saveBudget(periodType:String,periodKey:String,category:String,limit:Long) {
        val db=writableDatabase; val updated=db.update("budgets",android.content.ContentValues().apply { put("amount_limit",limit) },"period_type=? AND period_key=? AND category=?",arrayOf(periodType,periodKey,category)); if(updated==0) db.execSQL("INSERT INTO budgets(period_type,period_key,category,amount_limit) VALUES(?,?,?,?)",arrayOf(periodType,periodKey,category,limit))
    }
    fun deleteBudget(id:Long) { writableDatabase.delete("budgets","id=?",arrayOf(id.toString())) }
    fun goals():List<GoalRow> {
        val out=mutableListOf<GoalRow>()
        readableDatabase.rawQuery("SELECT id,name,target_amount,saved_amount,target_date FROM savings_goals ORDER BY id DESC",null).use { c -> while(c.moveToNext()) out.add(GoalRow(c.getLong(0),c.getString(1),c.getLong(2),c.getLong(3),c.getString(4))) }
        return out
    }
    fun addGoal(name:String,target:Long,date:String) { writableDatabase.execSQL("INSERT INTO savings_goals(name,target_amount,target_date) VALUES(?,?,?)",arrayOf(name,target,date)) }
    fun addGoalSaving(id:Long,amount:Long) { require(amount>0); writableDatabase.execSQL("UPDATE savings_goals SET saved_amount=saved_amount+? WHERE id=?",arrayOf(amount,id)) }
    fun deleteGoal(id:Long) { writableDatabase.delete("savings_goals","id=?",arrayOf(id.toString())) }
    private fun createBankCardTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS bank_cards(id INTEGER PRIMARY KEY AUTOINCREMENT, bank_name TEXT NOT NULL, card_name TEXT NOT NULL DEFAULT '', card_number TEXT NOT NULL DEFAULT '', iban TEXT NOT NULL DEFAULT '', account_number TEXT NOT NULL DEFAULT '', image_uri TEXT DEFAULT NULL, expiry TEXT NOT NULL DEFAULT '', created TEXT DEFAULT CURRENT_TIMESTAMP)")
    }
    data class BankCard(val id:Long,val bankName:String,val cardName:String,val cardNumber:String,val iban:String,val accountNumber:String,val imageUri:String?,val expiry:String="")
    fun bankCards():List<BankCard> { val out=mutableListOf<BankCard>(); readableDatabase.rawQuery("SELECT id,bank_name,card_name,card_number,iban,account_number,image_uri,expiry FROM bank_cards ORDER BY id DESC",null).use { c -> while(c.moveToNext()) out.add(BankCard(c.getLong(0),c.getString(1),c.getString(2),reveal(c.getString(3)),reveal(c.getString(4)),reveal(c.getString(5)),if(c.isNull(6)) null else c.getString(6),c.getString(7).let { if(it.isBlank()) "" else reveal(it) })) }; return out }
    fun addBankCard(bank:String,name:String,number:String,iban:String,account:String,image:String?,expiry:String="") { writableDatabase.execSQL("INSERT INTO bank_cards(bank_name,card_name,card_number,iban,account_number,image_uri,expiry) VALUES(?,?,?,?,?,?,?)",arrayOf(bank,name,protect(number),protect(iban),protect(account),image,if(expiry.isBlank()) "" else protect(expiry))) }
    fun deleteBankCard(id:Long) { writableDatabase.delete("bank_cards","id=?",arrayOf(id.toString())) }
    fun updateBankCard(id:Long,bank:String,name:String,number:String,iban:String,account:String,image:String?,expiry:String) {
        writableDatabase.execSQL("UPDATE bank_cards SET bank_name=?,card_name=?,card_number=?,iban=?,account_number=?,image_uri=?,expiry=? WHERE id=?",
            arrayOf(bank,name,protect(number),protect(iban),protect(account),image,if(expiry.isBlank()) "" else protect(expiry),id))
    }
    private fun queryTables(db:SQLiteDatabase):Set<String> {
        val names=mutableSetOf<String>()
        db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'",null).use { c -> while(c.moveToNext()) names.add(c.getString(0)) }
        return names
    }
    private fun migrateRemoveCardCvv(db:SQLiteDatabase) {
        if("bank_cards" !in queryTables(db)) return
        val columns=mutableSetOf<String>()
        db.rawQuery("PRAGMA table_info(bank_cards)",null).use { c -> while(c.moveToNext()) columns.add(c.getString(1)) }
        if("cvv" !in columns) {
            if("expiry" !in columns) db.execSQL("ALTER TABLE bank_cards ADD COLUMN expiry TEXT NOT NULL DEFAULT ''")
            return
        }
        val expiryExpr=if("expiry" in columns) "expiry" else "''"
        db.execSQL("ALTER TABLE bank_cards RENAME TO bank_cards_legacy_stage11")
        createBankCardTable(db)
        db.execSQL("""INSERT INTO bank_cards(id,bank_name,card_name,card_number,iban,account_number,image_uri,expiry,created)
            SELECT id,bank_name,card_name,card_number,iban,account_number,image_uri,$expiryExpr,created
            FROM bank_cards_legacy_stage11""")
        db.execSQL("DROP TABLE bank_cards_legacy_stage11")
    }
    private fun markSettlements(db:SQLiteDatabase) { db.execSQL("UPDATE tx SET kind=CASE kind WHEN 'بدهکاری' THEN 'تسویه طلب' ELSE 'تسویه بدهی' END WHERE kind IN ('بدهکاری','بستانکاری') AND EXISTS(SELECT 1 FROM entries e WHERE e.category='تسویه اشخاص' AND e.amount=tx.amount AND e.created=tx.created AND e.kind=CASE tx.kind WHEN 'بدهکاری' THEN 'درآمد' ELSE 'هزینه' END)") }
    
    fun updateAccount(id:Long,name:String,delta:Long) { writableDatabase.execSQL("UPDATE accounts SET name=?, opening_balance=opening_balance+? WHERE id=?",arrayOf<Any>(name,delta,id)) }
    fun deleteAccount(id:Long) {
        val db=writableDatabase; db.beginTransaction()
        try {
            // other accounts keep their balance when transfers with this one are removed
            db.execSQL("UPDATE accounts SET opening_balance=opening_balance+COALESCE((SELECT SUM(amount) FROM entries WHERE kind='انتقال' AND account_id=? AND target_account_id=accounts.id),0)-COALESCE((SELECT SUM(amount) FROM entries WHERE kind='انتقال' AND target_account_id=? AND account_id=accounts.id),0) WHERE id<>?",arrayOf<Any>(id,id,id))
            db.execSQL("DELETE FROM entries WHERE account_id=? OR target_account_id=?",arrayOf<Any>(id,id))
            db.execSQL("DELETE FROM recurring_payments WHERE account_id=?",arrayOf<Any>(id))
            db.delete("accounts","id=?",arrayOf(id.toString()))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE people ADD COLUMN photo_uri TEXT DEFAULT NULL")
        if (oldVersion < 3) createFinanceTables(db)
        if (oldVersion < 4) createDueTable(db)
        if (oldVersion < 5) createBankCardTable(db)
        if (oldVersion < 7) createBudgetTables(db)
        if (oldVersion < 8) createRecurringTable(db)
        if (oldVersion < 9) createStage9Tables(db)
        if (oldVersion < 6) {
            val rows=mutableListOf<Array<Any>>()
            db.rawQuery("SELECT id,card_number,iban,account_number FROM bank_cards",null).use { c ->
                while(c.moveToNext()) rows.add(arrayOf(c.getLong(0),protect(c.getString(1) ?: ""),protect(c.getString(2) ?: ""),protect(c.getString(3) ?: "")))
            }
            rows.forEach { db.execSQL("UPDATE bank_cards SET card_number=?,iban=?,account_number=? WHERE id=?",arrayOf(it[1],it[2],it[3],it[0])) }
        }
        if (oldVersion < 10) markSettlements(db)
        if (oldVersion < 11) {
            fun hasColumn(table:String, column:String):Boolean {
                var found=false
                db.rawQuery("PRAGMA table_info($table)",null).use { c ->
                    while(c.moveToNext()) if(c.getString(1)==column) found=true
                }
                return found
            }
            if(!hasColumn("entries","due_id")) db.execSQL("ALTER TABLE entries ADD COLUMN due_id INTEGER")
            if(!hasColumn("tx","entry_id")) db.execSQL("ALTER TABLE tx ADD COLUMN entry_id INTEGER")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_entries_due ON entries(due_id)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_tx_entry ON tx(entry_id)")
        }
            if (oldVersion < 12) {
            fun hasColumn(table:String, column:String):Boolean {
                var found=false
                db.rawQuery("PRAGMA table_info($table)",null).use { c ->
                    while(c.moveToNext()) if(c.getString(1)==column) found=true
                }
                return found
            }
            if(!hasColumn("entries","due_id")) db.execSQL("ALTER TABLE entries ADD COLUMN due_id INTEGER")
            if(!hasColumn("tx","entry_id")) db.execSQL("ALTER TABLE tx ADD COLUMN entry_id INTEGER")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_entries_due ON entries(due_id)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_tx_entry ON tx(entry_id)")
            migrateRemoveCardCvv(db)
        }
    }
    data class DueRow(val id:Long, val personId:Long, val personName:String, val direction:String, val amount:Long, val paid:Long, val dueDate:String, val note:String) { val remaining:Long get() = (amount-paid).coerceAtLeast(0) }
    fun dues():List<DueRow> {
        val out=mutableListOf<DueRow>()
        readableDatabase.rawQuery("SELECT d.id,d.person_id,p.name,d.direction,d.amount,d.paid,d.due_date,d.note FROM dues d JOIN people p ON p.id=d.person_id ORDER BY CASE WHEN d.amount>d.paid THEN 0 ELSE 1 END,d.due_date,d.id DESC",null).use { c -> while(c.moveToNext()) out.add(DueRow(c.getLong(0),c.getLong(1),c.getString(2),c.getString(3),c.getLong(4),c.getLong(5),c.getString(6),c.getString(7))) }
        return out
    }
    fun addDue(person:Long,direction:String,amount:Long,dueDate:String,note:String) {
        writableDatabase.execSQL("INSERT INTO dues(person_id,direction,amount,due_date,note) VALUES(?,?,?,?,?)",arrayOf(person,direction,amount,dueDate,note))
    }
    private fun insertSettlement(db:SQLiteDatabase,dueId:Long,personId:Long,accountId:Long,amount:Long,isReceivable:Boolean,note:String,category:String) {
        val financeKind=if(isReceivable) "درآمد" else "هزینه"
        val ledgerKind=if(isReceivable) "تسویه طلب" else "تسویه بدهی"
        db.execSQL("INSERT INTO entries(account_id,amount,kind,category,note,due_id) VALUES(?,?,?,?,?,?)",arrayOf(accountId,amount,financeKind,category,note,dueId))
        val entryId=db.rawQuery("SELECT last_insert_rowid()",null).use { c -> check(c.moveToFirst()); c.getLong(0) }
        val ledgerNote=if(note.isBlank()) "تسویه ${if(isReceivable) "طلب" else "بدهی"}" else note
        db.execSQL("INSERT INTO tx(person_id,amount,kind,note,entry_id) VALUES(?,?,?,?,?)",arrayOf(personId,amount,ledgerKind,ledgerNote,entryId))
    }
    fun settleDue(dueId:Long,accountId:Long,amount:Long,note:String) {
        val db=writableDatabase
        db.beginTransaction()
        try {
            val row=db.rawQuery("SELECT person_id,direction,amount,paid FROM dues WHERE id=?",arrayOf(dueId.toString())).use { c ->
                if(!c.moveToFirst()) null else longArrayOf(c.getLong(0),if(c.getString(1)=="طلب از شخص") 1L else 0L,c.getLong(2),c.getLong(3))
            } ?: error("تعهد پیدا نشد")
            require(amount>0 && amount<=row[2]-row[3]) { "مبلغ تسویه بیشتر از مانده است" }
            insertSettlement(db,dueId,row[0],accountId,amount,row[1]==1L,note,"تسویه اشخاص")
            val changed=db.compileStatement("UPDATE dues SET paid=paid+? WHERE id=? AND paid+?<=amount").apply {
                bindLong(1,amount); bindLong(2,dueId); bindLong(3,amount)
            }.executeUpdateDelete()
            check(changed==1) { "به‌روزرسانی مانده تعهد ناموفق بود" }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    fun deleteDue(id:Long) {
        val db=writableDatabase
        db.beginTransaction()
        try {
            // Keep historical settlement transactions, but detach them before removing the due.
            db.execSQL("UPDATE entries SET due_id=NULL WHERE due_id=?",arrayOf(id))
            db.delete("dues","id=?",arrayOf(id.toString()))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    fun dueTotals():Pair<Long,Long> { var receivable=0L; var payable=0L; dues().filter{it.remaining>0}.forEach { if(it.direction=="طلب از شخص") receivable+=it.remaining else payable+=it.remaining }; return receivable to payable }
    fun addPerson(name:String, phone:String, photoUri:String?=null) { writableDatabase.execSQL("INSERT INTO people(name,phone,photo_uri) VALUES(?,?,?)", arrayOf(name,phone,photoUri)) }
    fun personPhoto(personId:Long):String? {
        readableDatabase.rawQuery("SELECT photo_uri FROM people WHERE id=?", arrayOf(personId.toString())).use { c ->
            return if(c.moveToFirst()) c.getString(0) else null
        }
    }
    fun people(): List<Triple<Long,String,String>> {
        val out= mutableListOf<Triple<Long,String,String>>()
        readableDatabase.rawQuery("SELECT id,name,phone FROM people ORDER BY name",null).use { c -> while(c.moveToNext()) out.add(Triple(c.getLong(0),c.getString(1),c.getString(2))) }
        return out
    }
    fun setLastCreated(table:String,created:String) { require(table=="entries"||table=="tx"); writableDatabase.execSQL("UPDATE $table SET created=? WHERE id=(SELECT MAX(id) FROM $table)",arrayOf<Any>(created)) }
    fun addTx(person:Long, amount:Long, kind:String, note:String) {
        writableDatabase.execSQL("INSERT INTO tx(person_id,amount,kind,note) VALUES(?,?,?,?)", arrayOf(person,amount,kind,note))
    }
    data class AccountRow(val id:Long, val name:String, val type:String, val opening:Long, val balance:Long)
    data class EntryRow(val id:Long, val accountId:Long, val targetId:Long?, val accountName:String, val amount:Long, val kind:String, val category:String, val note:String, val created:String, val dueId:Long?)
    fun accounts():List<AccountRow> {
        val out=mutableListOf<AccountRow>()
        val sql="SELECT a.id,a.name,a.type,a.opening_balance, a.opening_balance + COALESCE(SUM(CASE WHEN e.kind='درآمد' THEN e.amount WHEN e.kind='هزینه' THEN -e.amount WHEN e.kind='انتقال' AND e.account_id=a.id THEN -e.amount WHEN e.kind='انتقال' AND e.target_account_id=a.id THEN e.amount ELSE 0 END),0) balance FROM accounts a LEFT JOIN entries e ON e.account_id=a.id OR (e.target_account_id=a.id AND e.kind='انتقال') GROUP BY a.id ORDER BY a.id"
        readableDatabase.rawQuery(sql,null).use { c -> while(c.moveToNext()) out.add(AccountRow(c.getLong(0),c.getString(1),c.getString(2),c.getLong(3),c.getLong(4))) }
        return out
    }
    fun addAccount(name:String,type:String,opening:Long) { writableDatabase.execSQL("INSERT INTO accounts(name,type,opening_balance) VALUES(?,?,?)",arrayOf(name,type,opening)) }
    fun addEntry(account:Long,target:Long?,amount:Long,kind:String,category:String,note:String) {
        val db=writableDatabase; db.beginTransaction()
        try {
            db.execSQL("INSERT INTO entries(account_id,target_account_id,amount,kind,category,note) VALUES(?,?,?,?,?,?)",arrayOf(account,target,amount,kind,category,note))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    fun entries():List<EntryRow> {
        val out=mutableListOf<EntryRow>()
        readableDatabase.rawQuery("SELECT e.id,e.account_id,e.target_account_id,a.name,e.amount,e.kind,e.category,e.note,e.created,e.due_id FROM entries e JOIN accounts a ON a.id=e.account_id ORDER BY e.created DESC,e.id DESC",null).use { c -> while(c.moveToNext()) out.add(EntryRow(c.getLong(0),c.getLong(1),if(c.isNull(2)) null else c.getLong(2),c.getString(3),c.getLong(4),c.getString(5),c.getString(6),c.getString(7),c.getString(8),if(c.isNull(9)) null else c.getLong(9))) }
        return out
    }
    fun deleteEntry(id:Long) {
        val db=writableDatabase
        db.beginTransaction()
        try {
            val row=db.rawQuery("SELECT amount,category,due_id FROM entries WHERE id=?",arrayOf(id.toString())).use { c ->
                if(!c.moveToFirst()) null else Triple(c.getLong(0),c.getString(1),if(c.isNull(2)) null else c.getLong(2))
            } ?: return
            val isSettlement=row.second=="تسویه اشخاص" || row.second=="تسویه گروهی"
            if(row.third!=null) {
                val changed=db.compileStatement("UPDATE dues SET paid=paid-? WHERE id=? AND paid>=?").apply {
                    bindLong(1,row.first); bindLong(2,row.third!!); bindLong(3,row.first)
                }.executeUpdateDelete()
                check(changed==1) { "تعهد مرتبط پیدا نشد یا مانده آن ناسازگار است؛ حذف انجام نشد" }
                db.delete("tx","entry_id=?",arrayOf(id.toString()))
            } else if(isSettlement) {
                error("این تسویه در نسخه قبلی ثبت شده و ارتباط دقیق آن با بدهی یا طلب مشخص نیست؛ برای جلوگیری از تغییر اشتباه مانده، حذف آن مجاز نیست.")
            }
            db.delete("entry_attachments","entry_id=?",arrayOf(id.toString()))
            val deleted=db.delete("entries","id=?",arrayOf(id.toString()))
            check(deleted==1) { "حذف تراکنش انجام نشد" }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    fun updateEntry(id:Long,account:Long,target:Long?,amount:Long,kind:String,category:String,note:String) {
        val db=writableDatabase
        val old=db.rawQuery("SELECT category,due_id FROM entries WHERE id=?",arrayOf(id.toString())).use { c ->
            if(!c.moveToFirst()) null else c.getString(0) to if(c.isNull(1)) null else c.getLong(1)
        } ?: error("تراکنش پیدا نشد")
        require(old.second==null && old.first!="تسویه اشخاص" && old.first!="تسویه گروهی" && category!="تسویه اشخاص" && category!="تسویه گروهی") {
            "برای اصلاح تسویه، ابتدا آن را حذف و دوباره ثبت کنید."
        }
        db.execSQL("UPDATE entries SET account_id=?,target_account_id=?,amount=?,kind=?,category=?,note=? WHERE id=?",arrayOf(account,target,amount,kind,category,note,id))
    }
    fun reportEntries(from:String, to:String):List<EntryRow> {
        val out=mutableListOf<EntryRow>()
        val clauses=mutableListOf<String>()
        val args=mutableListOf<String>()
        if(from.isNotBlank()) { clauses.add("date(e.created,'localtime')>=date(?)"); args.add(from) }
        if(to.isNotBlank()) { clauses.add("date(e.created,'localtime')<=date(?)"); args.add(to) }
        val where=if(clauses.isEmpty()) "" else " WHERE "+clauses.joinToString(" AND ")
        val sql="SELECT e.id,e.account_id,e.target_account_id,a.name,e.amount,e.kind,e.category,e.note,e.created,e.due_id FROM entries e JOIN accounts a ON a.id=e.account_id$where ORDER BY e.created DESC,e.id DESC"
        readableDatabase.rawQuery(sql,args.toTypedArray().takeIf{it.isNotEmpty()}).use { c -> while(c.moveToNext()) out.add(EntryRow(c.getLong(0),c.getLong(1),if(c.isNull(2)) null else c.getLong(2),c.getString(3),c.getLong(4),c.getString(5),c.getString(6),c.getString(7),c.getString(8),if(c.isNull(9)) null else c.getLong(9))) }
        return out
    }
    fun financeTotals():Pair<Long,Long> {
        var income=0L; var expense=0L
        readableDatabase.rawQuery("SELECT kind,COALESCE(SUM(amount),0) FROM entries WHERE kind IN ('درآمد','هزینه') GROUP BY kind",null).use { c -> while(c.moveToNext()) if(c.getString(0)=="درآمد") income=c.getLong(1) else expense=c.getLong(1) }
        return income to expense
    }
    fun accountTotal():Long=accounts().sumOf{it.balance}
    fun peopleCount():Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM people",null).use { it.moveToFirst(); return it.getInt(0) }
    }
    fun transactionCount():Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM tx",null).use { it.moveToFirst(); return it.getInt(0) }
    }
    fun totals(): Pair<Long,Long> {
        var debt=0L; var credit=0L
        readableDatabase.rawQuery("SELECT kind,COALESCE(SUM(amount),0) FROM tx GROUP BY kind",null).use { c ->
            while(c.moveToNext()) if(c.getString(0)=="بدهکاری") debt=c.getLong(1) else if(c.getString(0)=="بستانکاری") credit=c.getLong(1)
        }
        dues().forEach { if(it.direction=="طلب از شخص") debt+=it.remaining else credit+=it.remaining }
        return debt to credit
    }
    fun cashTotals():Pair<Long,Long> = readableDatabase.rawQuery("SELECT COALESCE(SUM(CASE WHEN kind IN ('بستانکاری','تسویه طلب') THEN amount ELSE 0 END),0),COALESCE(SUM(CASE WHEN kind IN ('بدهکاری','تسویه بدهی') THEN amount ELSE 0 END),0) FROM tx",null).use { c -> c.moveToFirst(); c.getLong(0) to c.getLong(1) }
    fun balance(person:Long):Long {
        readableDatabase.rawQuery("SELECT COALESCE(SUM(CASE kind WHEN 'بستانکاری' THEN amount WHEN 'بدهکاری' THEN -amount ELSE 0 END),0) FROM tx WHERE person_id=?", arrayOf(person.toString())).use { c -> c.moveToFirst(); return c.getLong(0) + dues().filter { it.personId==person }.sumOf { if(it.direction=="طلب از شخص") -it.remaining else it.remaining } }
    }
    fun transactions(): JSONArray {
        val arr=JSONArray()
        readableDatabase.rawQuery("SELECT person_id,amount,kind,note,created,entry_id FROM tx ORDER BY id",null).use { c ->
            while(c.moveToNext()) arr.put(JSONObject().put("person_id",c.getLong(0)).put("amount",c.getLong(1)).put("kind",c.getString(2)).put("note",c.getString(3)).put("created",c.getString(4)).put("entry_id",if(c.isNull(5)) JSONObject.NULL else c.getLong(5)))
        }
        return arr
    }
    data class TxRow(val id:Long, val personId:Long, val personName:String, val amount:Long, val kind:String, val note:String, val created:String)
    fun transactionRows(person:Long?=null): List<TxRow> {
        val out= mutableListOf<TxRow>()
        val sql = "SELECT tx.id,tx.person_id,people.name,tx.amount,tx.kind,COALESCE(tx.note,''),COALESCE(tx.created,'') FROM tx LEFT JOIN people ON people.id=tx.person_id " +
            (if(person==null) "" else "WHERE tx.person_id=? ") + "ORDER BY tx.created DESC,tx.id DESC"
        readableDatabase.rawQuery(sql, if(person==null) null else arrayOf(person.toString())).use { c ->
            while(c.moveToNext()) out.add(TxRow(c.getLong(0),c.getLong(1),c.getString(2) ?: "شخص حذف‌شده",c.getLong(3),c.getString(4),c.getString(5),c.getString(6)))
        }
        return out
    }
    fun updateTx(id:Long, person:Long, amount:Long, kind:String, note:String) {
        writableDatabase.execSQL("UPDATE tx SET person_id=?,amount=?,kind=?,note=? WHERE id=?", arrayOf(person,amount,kind,note,id))
    }
    fun deleteTx(id:Long) { writableDatabase.delete("tx","id=?",arrayOf(id.toString())) }

    private fun imageData(uri:String?):String {
        if(uri.isNullOrBlank()) return ""
        return try {
            appContext.contentResolver.openInputStream(Uri.parse(uri))?.use { input ->
                val out=java.io.ByteArrayOutputStream(); val buffer=ByteArray(8192); var total=0; val maxBytes=25*1024*1024
                while(true) { val count=input.read(buffer); if(count<0) break; total+=count; if(total>maxBytes) return ""; out.write(buffer,0,count) }
                Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP)
            } ?: ""
        } catch(e:Exception) { "" }
    }
    private fun restoreImage(data:String,prefix:String):String? {
        if(data.isBlank()) return null
        return try { val dir=File(appContext.filesDir,"restored_images").apply{mkdirs()}; val file=File(dir,"${prefix}_${System.currentTimeMillis()}_${(1000..9999).random()}.img"); file.writeBytes(Base64.decode(data,Base64.NO_WRAP)); Uri.fromFile(file).toString() } catch(e:Exception) { null }
    }
    private fun restoreAttachment(data:String,name:String):String? {
        if(data.isBlank() || data.length>36*1024*1024) return null
        return try {
            val dir=File(appContext.filesDir,"attachments").apply{mkdirs()}
            val safeName=name.replace(Regex("[^A-Za-z0-9._-]"),"_").take(70).ifBlank { "attachment.bin" }
            val file=File(dir,"${System.currentTimeMillis()}_${(1000..9999).random()}_$safeName")
            file.writeBytes(Base64.decode(data,Base64.NO_WRAP))
            androidx.core.content.FileProvider.getUriForFile(appContext,appContext.packageName+".fileprovider",file).toString()
        } catch(e:Exception) { null }
    }
    fun exportJson(sealCards:Boolean=false):String {
        val p=JSONArray()
        people().forEach { val photo=personPhoto(it.first); p.put(JSONObject().put("id",it.first).put("name",it.second).put("phone",it.third).put("photo_uri", photo ?: "").put("photo_data",imageData(photo))) }
        return JSONObject().put("format","daftar-hesab-man-v1")
            .put("app","دفتر حساب من").put("exported_at",System.currentTimeMillis())
            .put("people",p).put("bank_cards",JSONArray().also { a -> bankCards().forEach { c -> a.put(JSONObject().put("bank_name",c.bankName).put("card_name",c.cardName).put("card_number",if(sealCards) protect(c.cardNumber) else c.cardNumber).put("iban",if(sealCards) protect(c.iban) else c.iban).put("account_number",if(sealCards) protect(c.accountNumber) else c.accountNumber).put("expiry",if(sealCards) protect(c.expiry) else c.expiry).put("image_uri",c.imageUri ?: "").put("image_data",imageData(c.imageUri))) } }).put("budgets",JSONArray().also { a -> readableDatabase.rawQuery("SELECT period_type,period_key,category,amount_limit FROM budgets ORDER BY id",null).use { c -> while(c.moveToNext()) a.put(JSONObject().put("period_type",c.getString(0)).put("period_key",c.getString(1)).put("category",c.getString(2)).put("amount_limit",c.getLong(3))) } }).put("savings_goals",JSONArray().also { a -> goals().forEach { g -> a.put(JSONObject().put("name",g.name).put("target",g.target).put("saved",g.saved).put("target_date",g.targetDate)) } }).put("recurring_payments",JSONArray().also { a -> recurringPayments().forEach { r -> a.put(JSONObject().put("title",r.title).put("account_id",r.accountId).put("amount",r.amount).put("kind",r.kind).put("category",r.category).put("interval_months",r.intervalMonths).put("next_date",r.nextDate).put("note",r.note).put("active",r.active)) } }).put("categories",JSONArray().also { a -> categories().forEach { a.put(it) } }).put("checks",JSONArray().also { a -> checks().forEach { c -> a.put(JSONObject().put("number",c.number).put("direction",c.direction).put("person",c.person).put("bank",c.bank).put("amount",c.amount).put("issue_date",c.issueDate).put("due_date",c.dueDate).put("status",c.status).put("note",c.note)) } }).put("transactions",transactions()).put("accounts",JSONArray().also { a -> accounts().forEach { a.put(JSONObject().put("id",it.id).put("name",it.name).put("type",it.type).put("opening",it.opening)) } }).put("dues",JSONArray().also { a -> dues().forEach { d -> a.put(JSONObject().put("id",d.id).put("person_id",d.personId).put("direction",d.direction).put("amount",d.amount).put("paid",d.paid).put("due_date",d.dueDate).put("note",d.note)) } }).put("entries",JSONArray().also { a ->
                readableDatabase.rawQuery("SELECT id,account_id,target_account_id,amount,kind,category,note,created,due_id FROM entries ORDER BY id",null).use { c -> while(c.moveToNext()) a.put(JSONObject().put("id",c.getLong(0)).put("account_id",c.getLong(1)).put("target_account_id",if(c.isNull(2)) JSONObject.NULL else c.getLong(2)).put("amount",c.getLong(3)).put("kind",c.getString(4)).put("category",c.getString(5)).put("note",c.getString(6)).put("created",c.getString(7)).put("due_id",if(c.isNull(8)) JSONObject.NULL else c.getLong(8))) }
            }).put("attachments",JSONArray().also { a ->
                readableDatabase.rawQuery("SELECT entry_id,uri,display_name FROM entry_attachments ORDER BY id",null).use { c -> while(c.moveToNext()) a.put(JSONObject().put("entry_id",c.getLong(0)).put("display_name",c.getString(2)).put("data",imageData(c.getString(1)))) }
            }).toString(2)
    }
    fun importJson(json:String) {
        val obj=JSONObject(json); require(obj.optString("format")=="daftar-hesab-man-v1")
        val db=writableDatabase; db.beginTransaction()
        try {
            db.delete("tx",null,null); db.delete("people",null,null); db.delete("bank_cards",null,null)
            db.delete("checks",null,null); db.delete("categories",null,null); db.delete("entry_attachments",null,null)
            val cc=obj.optJSONArray("categories") ?: JSONArray(); for(i in 0 until cc.length()) db.execSQL("INSERT OR IGNORE INTO categories(name,kind) VALUES(?,'both')",arrayOf(cc.optString(i))); if(cc.length()==0) listOf("خوراک","حمل‌ونقل","مسکن","درمان","خرید","حقوق","قبض و خدمات","تسویه اشخاص","سایر").forEach{db.execSQL("INSERT OR IGNORE INTO categories(name,kind) VALUES(?,'both')",arrayOf(it))}
            val ck=obj.optJSONArray("checks") ?: JSONArray(); for(i in 0 until ck.length()) { val x=ck.getJSONObject(i); val amount=x.optLong("amount"); if(amount>0) db.execSQL("INSERT INTO checks(check_number,direction,person,bank,amount,issue_date,due_date,status,note) VALUES(?,?,?,?,?,?,?,?,?)",arrayOf(x.optString("number"),x.optString("direction","دریافتی"),x.optString("person"),x.optString("bank"),amount,x.optString("issue_date"),x.optString("due_date"),x.optString("status","در انتظار"),x.optString("note"))) }
            val ids=mutableMapOf<Long,Long>(); val p=obj.getJSONArray("people")
            for(i in 0 until p.length()) { val x=p.getJSONObject(i); db.execSQL("INSERT INTO people(name,phone,photo_uri) VALUES(?,?,?)",arrayOf(x.getString("name"),x.optString("phone"),restoreImage(x.optString("photo_data"),"person") ?: x.optString("photo_uri").takeIf { it.isNotBlank() })); ids[x.getLong("id")]=db.rawQuery("SELECT last_insert_rowid()",null).use { it.moveToFirst(); it.getLong(0) } }
            db.delete("dues",null,null)
            val importedDueIds=mutableMapOf<Long,Long>()
            val dd=obj.optJSONArray("dues") ?: JSONArray()
            for(i in 0 until dd.length()) {
                val x=dd.getJSONObject(i); val pid=ids[x.optLong("person_id")] ?: continue
                db.execSQL("INSERT INTO dues(person_id,direction,amount,paid,due_date,note) VALUES(?,?,?,?,?,?)",arrayOf(pid,x.getString("direction"),x.getLong("amount"),x.optLong("paid"),x.optString("due_date"),x.optString("note")))
                if(x.has("id")) importedDueIds[x.optLong("id")]=db.rawQuery("SELECT last_insert_rowid()",null).use { it.moveToFirst(); it.getLong(0) }
            }
            db.delete("budgets",null,null); db.delete("savings_goals",null,null)
            val bb=obj.optJSONArray("budgets") ?: JSONArray()
            for(i in 0 until bb.length()) { val x=bb.getJSONObject(i); val amount=x.optLong("amount_limit"); if(amount>0) db.execSQL("INSERT OR REPLACE INTO budgets(period_type,period_key,category,amount_limit) VALUES(?,?,?,?)",arrayOf(x.optString("period_type","monthly"),x.optString("period_key"),x.optString("category"),amount)) }
            val gg=obj.optJSONArray("savings_goals") ?: JSONArray()
            for(i in 0 until gg.length()) { val x=gg.getJSONObject(i); val target=x.optLong("target"); if(target>0) db.execSQL("INSERT INTO savings_goals(name,target_amount,saved_amount,target_date) VALUES(?,?,?,?)",arrayOf(x.optString("name"),target,x.optLong("saved").coerceAtLeast(0),x.optString("target_date"))) }
            val bc=obj.optJSONArray("bank_cards") ?: JSONArray(); for(i in 0 until bc.length()) { val x=bc.getJSONObject(i); val expiry=x.optString("expiry"); db.execSQL("INSERT INTO bank_cards(bank_name,card_name,card_number,iban,account_number,image_uri,expiry) VALUES(?,?,?,?,?,?,?)",arrayOf(x.optString("bank_name"),x.optString("card_name"),protect(x.optString("card_number")),protect(x.optString("iban")),protect(x.optString("account_number")),restoreImage(x.optString("image_data"),"card") ?: x.optString("image_uri").takeIf{it.isNotBlank()},if(expiry.isBlank()) "" else protect(expiry))) }
            val importedTxEntryRefs=mutableListOf<Pair<Long,Long>>()
            val a=obj.getJSONArray("transactions")
            for(i in 0 until a.length()) {
                val x=a.getJSONObject(i)
                db.execSQL("INSERT INTO tx(person_id,amount,kind,note,created,entry_id) VALUES(?,?,?,?,?,NULL)",arrayOf(ids[x.optLong("person_id")] ?: 0L,x.getLong("amount"),x.getString("kind"),x.optString("note"),x.optString("created")))
                if(!x.isNull("entry_id")) {
                    val txId=db.rawQuery("SELECT last_insert_rowid()",null).use { it.moveToFirst(); it.getLong(0) }
                    importedTxEntryRefs.add(txId to x.optLong("entry_id"))
                }
            }
            db.delete("recurring_payments",null,null)
            val importedAccountIds=mutableMapOf<Long,Long>()
            val importedEntryIds=mutableMapOf<Long,Long>()
            if(obj.has("accounts")) {
                db.delete("entries",null,null); db.delete("accounts",null,null)
                val aa=obj.getJSONArray("accounts")
                for(i in 0 until aa.length()) { val x=aa.getJSONObject(i); db.execSQL("INSERT INTO accounts(name,type,opening_balance) VALUES(?,?,?)",arrayOf(x.getString("name"),x.optString("type","نقدی"),x.optLong("opening"))); importedAccountIds[x.optLong("id",(i+1).toLong())]=db.rawQuery("SELECT last_insert_rowid()",null).use { it.moveToFirst(); it.getLong(0) } }
                val ee=obj.optJSONArray("entries") ?: JSONArray()
                for(i in 0 until ee.length()) {
                    val x=ee.getJSONObject(i)
                    val source=importedAccountIds[x.optLong("account_id")] ?: importedAccountIds.values.firstOrNull() ?: 1L
                    val target=if(x.isNull("target_account_id")) null else importedAccountIds[x.optLong("target_account_id")]
                    val dueId=if(x.isNull("due_id")) null else importedDueIds[x.optLong("due_id")]
                    db.execSQL("INSERT INTO entries(account_id,target_account_id,amount,kind,category,note,created,due_id) VALUES(?,?,?,?,?,?,?,?)",arrayOf(source,target,x.getLong("amount"),x.getString("kind"),x.optString("category"),x.optString("note"),x.optString("created"),dueId))
                    if(x.has("id")) importedEntryIds[x.optLong("id")]=db.rawQuery("SELECT last_insert_rowid()",null).use { it.moveToFirst(); it.getLong(0) }
                }
                val attachmentsArray=obj.optJSONArray("attachments") ?: JSONArray()
                for(i in 0 until attachmentsArray.length()) { val x=attachmentsArray.getJSONObject(i); val newEntry=importedEntryIds[x.optLong("entry_id")] ?: continue; val restored=restoreAttachment(x.optString("data"),x.optString("display_name")) ?: continue; db.execSQL("INSERT INTO entry_attachments(entry_id,uri,display_name) VALUES(?,?,?)",arrayOf(newEntry,restored,x.optString("display_name","سند"))) }
            }
            importedTxEntryRefs.forEach { (txId,sourceEntryId) ->
                val newEntryId=importedEntryIds[sourceEntryId] ?: return@forEach
                db.execSQL("UPDATE tx SET entry_id=? WHERE id=?",arrayOf(newEntryId,txId))
            }
            val rr=obj.optJSONArray("recurring_payments") ?: JSONArray()
            for(i in 0 until rr.length()) {
                val x=rr.getJSONObject(i); val accountId=importedAccountIds[x.optLong("account_id")] ?: continue
                val nextDate=x.optString("next_date"); val amount=x.optLong("amount")
                if(amount>0 && nextDate.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) db.execSQL("INSERT INTO recurring_payments(title,account_id,amount,kind,category,interval_months,next_date,note,active) VALUES(?,?,?,?,?,?,?,?,?)",arrayOf(x.optString("title"),accountId,amount,x.optString("kind","هزینه"),x.optString("category"),x.optInt("interval_months",1).coerceAtLeast(1),nextDate,x.optString("note"),if(x.optBoolean("active",true)) 1 else 0))
            }
            markSettlements(db)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}

class MainActivity : Activity() {
    private lateinit var store:Store
    private lateinit var body:LinearLayout
    private val nf=NumberFormat.getNumberInstance(Locale("fa","IR"))
    private val createBackup=4101; private val openBackup=4102
    private val pickContact=4104; private val pickPersonPhoto=4105; private val pickBankCardPhoto=4107; private val pickEntryAttachment=4108; private val captureBankCard=4110; private val cropBankCard=4111
    private var pendingAttachmentEntryId:Long?=null
    private var pendingBankCardPhoto:Uri?=null
    private var cameraOutputUri:Uri?=null
    private var bankScanTarget:Uri?=null
    private var bankDraft= arrayOf("","","","","")
    private var personNameField:EditText?=null
    private var personPhoneField:EditText?=null
    private var pendingPersonPhoto:Uri?=null
    private val prefs by lazy { getSharedPreferences("security", MODE_PRIVATE) }
    private var unlocked=false
    private var currentScreen=""
    private val screenStack=mutableListOf<String>()
    // Returns to the nearest earlier list screen; forms are skipped.
    private fun goBack() {
        val screens=mapOf<String,()->Unit>("خانه" to { showHome() },"امکانات بیشتر" to { showMore() },"تعهدات" to { showPlanning() },
            "گردش مالی" to { showFinanceHistory() },"حساب‌ها و کیف پول" to { showAccounts() },"اشخاص و طرف‌حساب‌ها" to { showPeople() },
            "بدهی‌ها و طلب‌ها" to { showDues() },"تنظیمات" to { showSettings() },"مدیریت بودجه و پس‌انداز" to { showBudget() },
            "مدیریت چک‌ها" to { showChecks() },"دسته‌بندی‌های مالی" to { showCategories() },"پشتیبان‌گیری و بازیابی" to { showBackup() },
            "پرداخت‌های تکرارشونده" to { showRecurring() },"وام و اقساط" to { showInstallments() },tr("کارت‌های بانکی","Bank cards") to { showBankCards() })
        if(screenStack.isNotEmpty()) screenStack.removeAt(screenStack.lastIndex)
        while(screenStack.isNotEmpty() && screenStack.last() !in screens) screenStack.removeAt(screenStack.lastIndex)
        screens[screenStack.lastOrNull() ?: "خانه"]?.invoke()
    }
    private var pendingPdf:ByteArray?=null
    private var pendingReport:ByteArray?=null
    private var pendingReportName:String="financial-report.csv"
    private var pendingBackupPassword:String?=null
    private var smsChangeReceiverRegistered=false
    private var lastHomeSmsCount=-1
    private val smsChangeReceiver=object:BroadcastReceiver() {
        override fun onReceive(context:Context,intent:Intent) {
            if(unlocked && currentScreen=="خانه") showHome()
        }
    }
    override fun onCreate(savedInstanceState:Bundle?) {
        val style=prefs.getInt("ui_style",0).coerceIn(0,2)
        usePalette(style); setTheme(if(style==2) R.style.AppThemeDark else R.style.AppTheme)
        super.onCreate(savedInstanceState); store=Store(this)
        window.statusBarColor=HEADER; window.navigationBarColor=SURFACE
        window.decorView.systemUiVisibility=if(style==2) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        if(ReminderReceiver.enabled(this)) ReminderReceiver.schedule(this)
        savedInstanceState?.let { b ->
            cameraOutputUri=b.getString("cameraUri")?.let { Uri.parse(it) }
            b.getStringArray("bankDraft")?.let { d -> bankDraft=Array(d.size) { d[it] } }
            if(b.containsKey("attachmentEntry")) pendingAttachmentEntryId=b.getLong("attachmentEntry")
        }
        // Keep the interface consistently Persian until the complete English catalogue is ready.
                val pinHash=prefs.getString("pin_hash", null)
        if(pinHash.isNullOrBlank() && prefs.getString("pin",null)!=null) {
            val legacy=prefs.getString("pin","")!!; savePin(legacy); prefs.edit().remove("pin").apply()
        }
        if(reopenSettings) { reopenSettings=false; unlocked=true; screenStack.add("خانه"); showSettings() }
        else if(prefs.getString("pin_hash",null).isNullOrBlank()) { unlocked=true; if(prefs.getBoolean("onboarded",false)) { showHome(); if(prefs.getBoolean("tour",false)) { prefs.edit().remove("tour").apply(); showTour(0) } } else showSetup(-1) } else showLock()
    }
    override fun onStart() {
        super.onStart()
        if(!smsChangeReceiverRegistered) {
            ContextCompat.registerReceiver(this,smsChangeReceiver,IntentFilter(SmsReceiver.ACTION_PENDING_CHANGED),ContextCompat.RECEIVER_NOT_EXPORTED)
            smsChangeReceiverRegistered=true
        }
    }
    override fun onStop() {
        if(smsChangeReceiverRegistered) {
            runCatching { unregisterReceiver(smsChangeReceiver) }
            smsChangeReceiverRegistered=false
        }
        super.onStop()
    }
    override fun onResume() {
        super.onResume()
        if(unlocked && currentScreen=="خانه") {
            val count=SmsReceiver.pending(this).length()
            if(count!=lastHomeSmsCount) showHome()
        }
    }

    override fun onSaveInstanceState(outState:Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("cameraUri",cameraOutputUri?.toString()); outState.putStringArray("bankDraft",bankDraft)
        pendingAttachmentEntryId?.let { outState.putLong("attachmentEntry",it) }
    }
    @Deprecated("Deprecated in Android but supported")
    override fun onRequestPermissionsResult(requestCode:Int, permissions:Array<out String>, grantResults:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==88) {
            val granted=grantResults.isNotEmpty() && grantResults[0]==android.content.pm.PackageManager.PERMISSION_GRANTED
            SmsReceiver.setEnabled(this,granted)
            toast(if(granted) "دریافت پیامک بانکی فعال شد" else "مجوز پیامک داده نشد؛ دریافت پیامک فعال نشد")
            showSettings()
        }
    }

    @Deprecated("Deprecated in Android but supported")
    override fun onBackPressed() {
        if(unlocked && currentScreen!="خانه") goBack()
        else if(unlocked) android.app.AlertDialog.Builder(this).setTitle("خروج از برنامه").setMessage("می‌خواهید خارج شوید؟").setNegativeButton("خیر",null).setPositiveButton("بله") { _,_ -> finish() }.showLocal()
        else super.onBackPressed()
    }
    private fun isEnglish() = prefs.getString("language","fa")=="en"
    private fun isJalali() = prefs.getString("calendar","jalali")=="jalali"
    private fun tr(fa:String,en:String):String = if(isEnglish()) en else fa
    private val currencies=listOf("تومان" to "Toman","ریال" to "Rial","دلار آمریکا" to "USD","یورو" to "EUR","پوند" to "GBP","درهم امارات" to "AED","لیر ترکیه" to "TRY","دینار عراق" to "IQD","افغانی" to "AFN")
    private fun currency()=prefs.getInt("currency",0).coerceIn(0,currencies.lastIndex)
    private fun unitFa()=currencies[currency()].first
    private fun unit()=if(isEnglish()) currencies[currency()].second else unitFa()
    // Amounts are stored as entered in Toman; only Rial has a fixed rate (x10). Other currencies change the label.
    private fun shown(v:Long)=if(currency()==1) v*10 else v
    private fun amountValue(input:String):Long?=numberValue(input)?.let { if(currency()==1) it/10 else it }
    private fun money(v:Long)=NumberFormat.getNumberInstance(if(isEnglish()) Locale.US else Locale("fa","IR")).format(shown(v))+" "+unit()
    // created is saved as UTC "yyyy-MM-dd HH:mm:ss"; show it in local time and the chosen calendar
    private fun stamp(created:String):String = runCatching {
        val utc=java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.US).apply { timeZone=java.util.TimeZone.getTimeZone("UTC") }
        val local=java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.US).format(utc.parse(created)!!)
        dateFromStored(local.take(10))+"  "+local.drop(11)
    }.getOrDefault(created)

    private val englishWords = mapOf(
        "دفتر حساب من" to "NUVORO", "خانه" to "Home", "حساب‌ها" to "Accounts", "اشخاص" to "People", "ثبت مالی" to "New Entry", "بیشتر" to "More",
        "امکانات بیشتر" to "More", "اشخاص و طرف‌حساب‌ها" to "People & Contacts", "افزودن شخص" to "Add person", "افزودن حساب" to "Add account",
        "نام" to "Name", "شماره تماس" to "Phone number", "تلفن" to "Phone", "مبلغ" to "Amount", "شرح" to "Description", "توضیحات" to "Notes",
        "ذخیره" to "Save", "حذف" to "Delete", "ویرایش" to "Edit", "انصراف" to "Cancel", "لغو" to "Cancel", "بازگشت" to "Back",
        "درآمد" to "Income", "هزینه" to "Expense", "انتقال" to "Transfer", "بدهی" to "Debt", "طلب" to "Receivable", "بدهکاری‌ها" to "Debts", "بستانکاری‌ها" to "Credits",
        "گزارش‌ها و تحلیل مالی" to "Reports & Analytics", "گزارش گردش مالی" to "Transaction history", "سررسیدها و تسویه اقساط" to "Due dates & installments",
        "ثبت بدهی و طلب اشخاص" to "People debts & receivables", "گردش حساب اشخاص" to "People ledger", "پشتیبان‌گیری و بازیابی" to "Backup & Restore", "امنیت و رمز ورود" to "Security & PIN",
        "مدیریت حساب‌ها" to "Manage accounts", "آخرین تراکنش‌ها" to "Recent transactions", "دسترسی سریع" to "Quick actions", "حساب‌های مالی" to "Financial accounts",
        "موجودی حساب‌ها" to "Account balance", "درآمد ثبت‌شده" to "Recorded income", "هزینه ثبت‌شده" to "Recorded expenses", "تنظیمات زبان، تقویم و کارت‌های بانکی" to "Language, calendar & bank cards",
        "طرف حساب" to "Contact", "تاریخ سررسید" to "Due date", "دسته‌بندی" to "Category", "نوع" to "Type", "مانده" to "Balance", "سررسید: " to "Due: ", "مبلغ: " to "Amount: ", "پرداخت‌شده: " to "Paid: ", "طلب‌های باز: " to "Open receivables: ", "بدهی‌های باز: " to "Open debts: ", "شماره کارت" to "Card number", "شماره شبا" to "IBAN", "شماره حساب" to "Account number",
        "کارت‌های بانکی" to "Bank cards", "افزودن کارت بانکی" to "Add bank card", "تصویر کارت" to "Card image", "نام بانک" to "Bank name", "عنوان دلخواه" to "Custom label", "عنوان کارت" to "Card label", "کپی" to "Copy", "کپی شد" to "Copied", "انتخاب عکس کارت" to "Choose card image", "ذخیره کارت" to "Save card", "حذف کارت" to "Delete card", "شماره شبا / IBAN" to "IBAN", "تنظیمات" to "Settings", "زبان برنامه" to "App language", "نوع تقویم" to "Calendar system", "ذخیره تنظیمات" to "Save settings", "مدیریت کارت‌های بانکی" to "Manage bank cards", "شمسی" to "Jalali", "میلادی" to "Gregorian",
        "بدهی‌ها و طلب‌ها" to "Debts & Receivables", "بدهی به شخص" to "Debt to person", "طلب از شخص" to "Receivable from person", "بدهی‌های باز" to "Open debts", "طلب‌های باز" to "Open receivables", "ثبت طلب یا بدهی" to "Add debt or receivable", "ثبت بدهی و طلب اشخاص" to "People debts & receivables", "ثبت تسویه" to "Record settlement", "ثبت تسویه / دریافت یا پرداخت" to "Record settlement / receipt or payment", "مبلغ کل به تومان" to "Total amount in IRR", "مبلغ به تومان" to "Amount in IRR", "موجودی اولیه به تومان" to "Opening balance in IRR",
        "نمای کلی حساب‌ها" to "Account overview", "حساب‌ها و کیف پول" to "Accounts & wallets", "وضعیت فعلی حساب‌ها" to "Current account status", "موجودی تمام حساب‌ها" to "Total account balance", "مانده خالص بدهی و طلب اشخاص" to "Net people balance", "مانده تعهدات اشخاص" to "People commitments balance", "سررسیدها و تعهدات" to "Due dates & commitments", "مدیریت بدهی‌ها، طلب‌ها و اقساط" to "Manage debts, receivables & installments",
        "گزارش‌های مالی" to "Financial reports", "خلاصه عملکرد در بازه انتخابی" to "Summary for selected period", "تحلیل بر اساس دسته‌بندی" to "Category analysis", "اعمال بازه و محاسبه گزارش" to "Apply period and calculate", "بازه گزارش؛ برای گزارش کامل، تاریخ‌ها را خالی بگذارید." to "Report period; leave dates empty for all records.", "از تاریخ شمسی YYYY-MM-DD (اختیاری)" to "From Jalali date YYYY-MM-DD (optional)", "تا تاریخ شمسی YYYY-MM-DD (اختیاری)" to "To Jalali date YYYY-MM-DD (optional)", "تاریخ را با قالب YYYY-MM-DD وارد کنید" to "Enter date as YYYY-MM-DD", "تاریخ شروع نباید بعد از پایان باشد" to "Start date must not be after end date", "تاریخ سررسید" to "Due date", "سررسید شمسی؛ مثال ۱۴۰۵/۱۰/۱۵" to "Due date (Jalali), e.g. 1405/10/15", "Due date Gregorian; example 2026-12-22" to "Due date Gregorian; example 2026-12-22",
        "اطلاعات کارت‌ها فقط روی همین دستگاه ذخیره می‌شود." to "Card details are stored only on this device.", "زبان و تقویم مستقل از یکدیگر انتخاب می‌شوند." to "Language and calendar are independent settings.", "هنوز کارتی اضافه نشده است." to "No bank cards have been added yet.", "تصویر کارت انتخاب نشده است" to "No card image selected", "تصویر کارت انتخاب شد" to "Card image selected", "نام بانک و حداقل یکی از شماره‌ها الزامی است." to "Bank name and at least one number are required.", "این کارت حذف شود؟" to "Delete this card?", "کارت بانکی" to "Bank card", "نام حساب" to "Account name", "نوع حساب" to "Account type", "موجودی اولیه" to "Opening balance", "بانکی" to "Bank", "نقدی" to "Cash", "کیف پول" to "Wallet", "پس‌انداز" to "Savings", "سایر" to "Other",
        "انتخاب از دفتر تلفن گوشی" to "Choose from phone contacts", "انتخاب عکس از گالری" to "Choose photo from gallery", "ثبت عملیات مالی" to "Record financial entry", "ثبت عملیات" to "Save entry", "عملیات مالی ثبت شد" to "Financial entry saved", "تراکنش ثبت شد" to "Transaction saved", "هنوز تراکنشی ثبت نشده است." to "No transactions yet.", "هنوز شخصی ثبت نشده است." to "No people added yet.", "ابتدا یک شخص اضافه کنید." to "Add a person first.", "هنوز عملیات مالی ثبت نشده است." to "No financial entries yet.", "هنوز طلب یا بدهی سررسیدداری ثبت نشده است." to "No due debts or receivables yet.", "ذخیره‌سازی محلی فعال است · اطلاعات روی همین گوشی نگهداری می‌شود." to "Local storage is active · data stays on this device.", "اطلاعات حساب‌ها در پایگاه داده داخلی گوشی ثبت می‌شوند و با بستن برنامه از بین نمی‌روند." to "Account data is stored in the phone database and remains after closing the app.", "حالت فعلی: ذخیره‌سازی محلی و مستقل از اینترنت" to "Current mode: local and offline storage", "برای ورود، رمز چهاررقمی را وارد کنید." to "Enter your four-digit PIN to continue.", "رمز عبور" to "Password", "ذخیره رمز" to "Save PIN", "غیرفعال‌کردن رمز" to "Disable PIN", "ورود" to "Sign in", "توضیحات (اختیاری)" to "Notes (optional)", "شرح تراکنش (اختیاری)" to "Transaction note (optional)", "شماره تماس (اختیاری)" to "Phone number (optional)", "انتخاب عکس از گالری" to "Choose photo from gallery", "عکس اختیاری است؛ می‌توانی بعداً هم آن را تغییر دهی." to "Photo is optional; you can change it later.", "نام و نام خانوادگی" to "Full name", "نام را وارد کنید" to "Enter a name", "مبلغ معتبر وارد کنید" to "Enter a valid amount", "نوع تراکنش" to "Transaction type", "نوع عملیات" to "Entry type", "طرف حساب" to "Contact", "حساب مبدا" to "Source account", "حساب مقصد (فقط برای انتقال)" to "Destination account (for transfers)", "مقصد انتقال" to "Transfer destination", "حساب" to "Account", "حساب بانکی" to "Bank account", "کیف پول نقدی" to "Cash wallet", "دریافت" to "Receive", "پرداخت" to "Payment", "دریافت" to "Receipt", "بدهکاری" to "Debit", "بستانکاری" to "Credit", "خروجی PDF گزارش" to "Export PDF report", "خروجی Excel-compatible CSV" to "Export Excel-compatible CSV", "پشتیبان‌گیری و بازیابی" to "Backup & Restore", "ساخت فایل پشتیبان" to "Create backup file", "بازیابی از فایل پشتیبان" to "Restore from backup file", "بازیابی آخرین پشتیبان خودکار" to "Restore latest automatic backup"
    )
    private val moreWords = """وام و اقساط=Loans & installments;پرداخت‌های تکرارشونده=Recurring payments;گردش حساب اشخاص=People ledger;تعهدات=Commitments;سبک ظاهری=Appearance;همه تراکنش‌ها=All transactions;تسویه‌شده=Settled;هزینه‌های این ماه=This month by category;سایر=Other;سایر دسته‌ها=Other categories;وام و اقساط=Loans and installments;روشن کردن یادآور روزانه=Enable daily reminder;خاموش کردن یادآور=Disable reminder;برنامه‌ریزی اقساط=Plan installments;عنوان وام=Loan title;مبلغ هر قسط به تومان=Installment amount (Toman);تعداد اقساط=Number of installments;وام‌دهنده یا وام‌گیرنده=Lender or borrower;ساخت اقساط=Create installments;تراکنش‌ها=Transactions;برنامه‌ریزی=Planning;درآمد این ماه=Income this month;هزینه این ماه=Expenses this month;سررسیدهای نزدیک=Upcoming dues;آخرین تراکنش‌ها=Recent transactions;＋ ثبت اولین تراکنش=＋ Add first transaction;حساب=Account;حساب مقصد=To account;اعمال زبان=Apply language;فارسی=Persian;تقویم=Calendar;ثبت=Add;کارت‌ها=Cards;گردش مالی=Cash flow;خلاصه مالی شما=Your summary;همه حساب‌ها و جریان پول در یک نگاه=All accounts at a glance;مانده خالص اشخاص=Net people balance;مقایسه درآمد و هزینه=Income vs expense;مجموع مبالغ ثبت‌شده در حساب‌های مالی=Totals across accounts;شخصی‌سازی NUVORO=Personalize NUVORO;تنظیمات را از بخش‌های جداگانه مدیریت کنید.=Manage your preferences.;مدیریت و امنیت=Management and security;پشتیبان‌گیری=Backup;امنیت=Security;دسته‌بندی‌ها=Categories;همگام‌سازی Google Drive=Google Drive sync;همه امکانات NUVORO=All features;روزمره=Everyday;اشخاص و تعهدات=People and debts;برنامه‌ریزی و گزارش=Planning and reports;ابزارها=Tools;مدیریت چک‌ها=Checks;چک‌ها=Checks;جست‌وجوی پیشرفته=Advanced search;انتقال گروهی=Bulk transfer;تسویه گروهی=Bulk settlement;بدهی و طلب=Debts;گردش حساب شخص=Person ledger;گردش همه حساب‌ها=All ledgers;پرداخت تکرارشونده=Recurring payments;تحلیل مالی=Analytics;بودجه و اهداف=Budgets and goals;گزارش مالی=Reports;موجودی=Balance;ثبت عملیات برای این حساب=New entry for this account;مشاهده گردش مالی=View cash flow;＋ افزودن حساب جدید=＋ Add account;＋ افزودن شخص=＋ Add person;ثبت تراکنش برای این شخص=New transaction;مشاهده گردش حساب=View ledger;ثبت تراکنش=Save transaction;بستانکار=Creditor;بدهکار=Debtor;ذخیره شخص=Save person;اطلاعات شخص=Person details;طرف حساب=Contact;تراکنش=transactions;＋ ثبت طلب یا بدهی جدید=＋ New debt;مانده طلب‌ها=Receivables;مانده بدهی‌ها=Debts;حذف مورد=Delete item;تعیین نشده=Not set;رسید PDF=PDF receipt;＋ افزودن رسید یا سند=＋ Attach receipt""".split(";").associate { it.substringBefore("=") to it.substringAfter("=") }
    private val screenWords = """تنظیمات ذخیره شد=Settings saved
اتصال Google Drive=Connect Google Drive
ذخیره‌سازی محلی فعال است. اتصال و همگام‌سازی ابری پس از ثبت OAuth Client اندروید و آزمایش رمزگذاری و بازیابی فعال می‌شود.=Data is stored on this device. Cloud sync is not available yet.
متوجه شدم=Got it
شماره کارت شناسایی شد؛ لطفاً بررسی کنید.=Card number detected. Please check it.
رمز واردشده صحیح نیست=Wrong PIN
امنیت برنامه=App security
برای محافظت از دفتر حساب، یک رمز چهاررقمی تعیین کنید.=Set a 4-digit PIN to protect your data.
رمز چهاررقمی جدید=New 4-digit PIN
رمز باید دقیقاً چهار رقم باشد=PIN must be 4 digits
رمز ورود به‌صورت هش‌شده ذخیره شد=PIN saved
قفل غیرفعال شد=Lock disabled
تراکنشی ثبت نشده است.=No transactions yet.
حذف تراکنش=Delete transaction
این تراکنش حذف شود؟=Delete this transaction?
ردیف تسویه قابل ویرایش نیست=Settlements cannot be edited
ویرایش تراکنش=Edit transaction
ساخت رسید ناموفق بود=Receipt failed
موجودی=Balance
نام حساب؛ مثلاً بانک ملت=Account name
ذخیره حساب=Save account
نام و موجودی معتبر وارد کنید=Enter a valid name and balance
حساب مبدا و مقصد باید متفاوت باشند=Accounts must differ
ویرایش عملیات مالی=Edit entry
پیوست=Attachment
بازکردن فایل ممکن نیست=Cannot open file
حذف عملیات=Delete entry
این عملیات مالی حذف شود؟=Delete this entry?
مانده طلب‌ها=Receivables
مانده بدهی‌ها=Payables
مبلغ=Amount
پرداخت‌شده=Paid
مانده=Remaining
سررسید=Due
این مورد سررسید حذف شود؟ تراکنش‌های تسویه قبلی حذف نمی‌شوند.=Delete this due? Earlier settlements are kept.
شرح یا توضیح=Description
شخص=Person
تاریخ معتبر نیست=Invalid date
مبلغ این تسویه؛ حداکثر {}=Settlement amount, at most {}
تسویه {}=Settle {}
مبلغ تسویه معتبر نیست=Invalid settlement amount
ثبت تسویه ناموفق بود=Settlement failed
درآمد=Income
هزینه=Expense
خالص=Net
تعداد عملیات=Entries
در این بازه عملیات درآمد یا هزینه‌ای ثبت نشده است.=No income or expense in this period.
طلب‌های باز=Open receivables
بدهی‌های باز=Open payables
نکته: تاریخ فیلتر بر اساس تاریخ میلادی ذخیره‌شده در پایگاه داده است. مانده حساب‌ها و بدهی/طلب، وضعیت فعلی را نشان می‌دهند؛ نه مانده تاریخی در انتهای بازه.=Balances and dues show the current state, not the state at the end of the period.
ساخت PDF ناموفق بود=PDF failed
مدیریت بودجه و پس‌انداز=Budgets and savings
بودجه ماهانه=Monthly budget
برای این ماه بودجه‌ای ثبت نشده است.=No budget for this month.
مصرف: {} از {}=Spent {} of {}
مانده بودجه=Budget left
حذف بودجه=Delete budget
این بودجه حذف شود؟=Delete this budget?
＋ تعریف بودجه ماهانه=＋ Monthly budget
بودجه سالانه=Yearly budget
برای این سال بودجه‌ای ثبت نشده است.=No budget for this year.
بودجه کل سال=Total yearly budget
بودجه کل ماه=Total monthly budget
دسته‌بندی=Category
＋ تعریف بودجه سالانه=＋ Yearly budget
اهداف پس‌انداز=Savings goals
＋ هدف جدید پس‌انداز=＋ New goal
هنوز هدف پس‌اندازی تعریف نشده است.=No savings goals yet.
{} از {}={} of {}
تاریخ هدف=Target date
＋ ثبت پس‌انداز=＋ Add saving
مبلغ پس‌انداز=Saving amount
افزودن به {}=Add to {}
حذف هدف=Delete goal
این هدف حذف شود؟=Delete this goal?
دسته‌بندی (خالی = بودجه کل)=Category (empty = total)
سقف بودجه به تومان=Budget limit (Toman)
نام هدف=Goal name
مبلغ هدف به تومان=Target amount (Toman)
تاریخ هدف (اختیاری)=Target date (optional)
هدف پس‌انداز جدید=New savings goal
نام و مبلغ معتبر وارد کنید=Enter a valid name and amount
اقساط، یادآورها و پرداخت‌های تکرارشونده=Installments, reminders, recurring payments
پرداخت‌های برنامه‌ریزی‌شده=Scheduled payments
پرداخت تکرارشونده با تأیید شما ثبت می‌شود؛ برنامه به‌صورت خودکار از حسابتان پول کم نمی‌کند.=Recurring payments are recorded only when you confirm.
＋ تعریف پرداخت تکرارشونده=＋ Recurring payment
هنوز پرداخت تکرارشونده‌ای تعریف نشده است.=No recurring payments yet.
دسته=Category
سررسید بعدی=Next due
ثبت این نوبت و انتقال به سررسید بعدی=Record and move to next date
{} به مبلغ {} در گردش مالی ثبت شود؟=Record {} for {}?
ثبت ناموفق بود=Saving failed
حذف برنامه=Delete schedule
برنامه تکرارشونده حذف شود؟ تراکنش‌های ثبت‌شده قبلی باقی می‌مانند.=Delete schedule? Recorded transactions are kept.
یادآوری سررسیدها=Due reminders
مورد سررسیددارِ باز وجود ندارد.=Nothing is due.
عنوان؛ مثال اجاره خانه=Title, e.g. rent
سررسید بعدی شمسی؛ مثال ۱۴۰۵/۱۰/۱۵=Next due date, e.g. 1405/10/15
توضیحات اختیاری=Notes (optional)
تکرار=Repeat
پرداخت تکرارشونده جدید=New recurring payment
عنوان، مبلغ و تاریخ معتبر وارد کنید=Enter title, amount and date
ذخیره ناموفق بود=Save failed
دسته‌بندی‌های مالی=Categories
＋ افزودن دسته‌بندی=＋ Add category
نام دسته‌بندی=Category name
دسته‌بندی جدید=New category
نامعتبر است=Invalid
حذف دسته‌بندی=Delete category
دسته حذف شود؟ سوابق مالی قبلی تغییر نمی‌کنند.=Delete category? Past records are unchanged.
＋ ثبت چک=＋ Add check
شماره چک=Check number
بانک=Bank
تاریخ صدور · {}=Issue date · {}
سررسید · {}=Due date · {}
چک جدید=New check
وضعیت=Status
تغییر وضعیت=Change status
وضعیت چک=Check status
حذف چک=Delete check
چک حذف شود؟=Delete check?
جست‌وجوی پیشرفته گردش مالی=Advanced search
جست‌وجو در توضیحات، دسته و حساب=Search notes, category, account
از تاریخ YYYY-MM-DD=From YYYY-MM-DD
تا تاریخ YYYY-MM-DD=To YYYY-MM-DD
جست‌وجو=Search
{} نتیجه={} results
عملیات گروهی=Bulk operations
برای انتقال گروهی حداقل دو حساب لازم است.=Bulk transfer needs two accounts.
مبلغ هر انتقال=Amount per transfer
تعداد انتقال (حداکثر ۱۰۰)=Number of transfers (max 100)
ثبت انتقال‌های گروهی=Record transfers
مقادیر انتقال معتبر نیست=Invalid values
انتقال‌های گروهی ثبت شد=Transfers recorded
خطا=Error
تعهد باز برای تسویه وجود ندارد=No open dues
ابتدا یک حساب ایجاد کنید=Create an account first
انتخاب بدهی‌ها و طلب‌ها=Select dues
ادامه=Continue
حداقل یک مورد انتخاب کنید=Select at least one
مبلغ تسویه برای هر مورد=Amount for each
حساب مقصد/مبدأ=Account
تسویه گروهی ({} مورد)=Bulk settlement ({})
تسویه گروهی ثبت شد=Settlement recorded
هیچ موردی ثبت نشد=Nothing was recorded
برای دسترسی سریع، هر بخش را انتخاب کنید.=Choose a section.
اول وام‌دهنده را به‌عنوان شخص ثبت کنید=Add the lender as a person first
تاریخ قسط اول؛ مثال ۱۴۰۵/۱۰/۱۵=First installment date, e.g. 1405/10/15
تعداد اقساط باید بین ۱ تا ۳۶۰ باشد=Use 1 to 360 installments
اقساط ثبت شد=Installments created
بستانکار=Creditor
برنامه مخاطبین در دسترس نیست=No contacts app
رمز پشتیبان (حداقل ۸ کاراکتر)=Backup password (8+ characters)
رمز فایل پشتیبان=Backup file password
رمز باید حداقل ۸ کاراکتر باشد=At least 8 characters
برای انتقال یا نگهداری امن اطلاعات، فایل پشتیبان JSON بسازید.=Create a backup file to move or keep your data.
ساخت فایل پشتیبان رمزگذاری‌شده=Create encrypted backup
بازیابی فایل پشتیبان=Restore backup file
فایل خروجی با رمز دلخواه و AES-GCM رمزگذاری می‌شود. رمز را جداگانه و در جای امن نگهداری کنید؛ بدون آن بازیابی ممکن نیست.=The file is encrypted with your password. Without it, restore is impossible.
اطلاعات فعلی با آخرین پشتیبان خودکار جایگزین شود؟=Replace current data with the last auto backup?
بازیابی=Restore
پشتیبان خودکار بازیابی شد=Auto backup restored
بازیابی پشتیبان خودکار ناموفق بود=Restore failed
پس از ثبت، ویرایش یا حذف اطلاعات، نسخه پشتیبان خودکار داخل حافظه خصوصی برنامه به‌روزرسانی می‌شود.=An automatic backup is updated after every change.
توجه: این نسخه هنوز به اینترنت یا سرور متصل نیست. برای پشتیبان‌گیری آنلاین واقعی باید بعداً سرور ایرانی و حساب کاربری راه‌اندازی شود. هیچ اطلاعاتی بدون اجازه شما ارسال نمی‌شود.=This version has no online backup. Nothing is sent without your permission.
اطلاعات مخاطب انتخاب‌شده وارد شد=Contact imported
عکس انتخاب شد؛ برای ثبت، شخص را ذخیره کنید=Photo selected. Save the person to keep it.
رسید PDF ذخیره شد=PDF receipt saved
گزارش ذخیره شد=Report saved
فایل پشتیبان ساخته شد=Backup created
خطا در انجام عملیات=Operation failed""".lines().associate { it.substringBeforeLast("=") to it.substringAfterLast("=") }
    private fun template(text:String):String? {
        for((fa,en) in screenWords) {
            if(!fa.contains("{}")) continue
            val m=Regex(fa.split("{}").joinToString("(.+?)") { Regex.escape(it) }).matchEntire(text) ?: continue
            var i=1
            return en.split("{}").reduce { a,b -> a+m.groupValues[i++]+b }
        }
        return null
    }
    private val phrases by lazy { """برگشت=Back|خانه=Home|حساب‌ها=Accounts|ثبت=Add|تعهدات=Dues|بیشتر=More|حساب کاربری=Profile|آموزش=Tutorial|انتقادات و پیشنهادات=Feedback
موجودی فعلی=Current balance|ویرایش حساب=Edit account|ویرایش / حذف حساب=Edit / delete account|حذف حساب=Delete account|حذف «=Delete «|حساب، موجودی و تراکنش‌هایش برای همیشه حذف می‌شود. موجودی حساب‌های دیگر تغییر نمی‌کند.=This account, its balance and transactions are deleted for good. Other balances stay the same.|حذف ناموفق بود=Could not delete|حذف=Delete|لغو=Cancel|ذخیره=Save|پاک کردن=Clear
ورود با اثر انگشت=Use fingerprint|ورود با رمز=Use PIN|عکس کاربر=Photo|عکس ذخیره نشد=Photo was not saved|انتخاب عکس=Choose photo|شماره موبایل=Mobile number|ایمیل=Email|شغل=Job|نام و نام خانوادگی=Full name|ذخیره شد=Saved|سلام، =Hello, 
تنظیمات اولیه=Initial setup|واحد پول=Currency|سبک ظاهری (بعد از پایان اعمال می‌شود)=Style (applies when you finish)|رنگی=Colorful|مینیمال بانکی=Minimal bank|تیره و مدرن=Modern dark|تقویم=Calendar|شمسی=Jalali|میلادی=Gregorian|ادامه=Continue|مشخصات شما=About you|همه اختیاری‌اند و روی همین گوشی می‌مانند.=All optional; kept on this phone.|شروع=Start
پیام شما در تلگرام برای @Ho3einyyy آماده می‌شود؛ آنجا دکمهٔ ارسال را بزنید.=Your message opens in Telegram for @Ho3einyyy; press send there.|نظر، ایراد یا پیشنهاد شما=Your comment or suggestion|ارسال در تلگرام=Send in Telegram|متن را بنویسید=Write your message|متن کپی هم شد؛ اگر در تلگرام نیامد، آن را بچسبانید=Text also copied; paste it if Telegram is empty|تلگرام پیدا نشد. متن کپی شد؛ برای @Ho3einyyy بفرستید=Telegram not found. Text copied; send it to @Ho3einyyy
خاموش‌کردن اثر انگشت=Turn fingerprint off|فعال‌کردن اثر انگشت=Turn fingerprint on|رمز و اثر انگشت=PIN and fingerprint|رسید تراکنش=Transaction receipt|طرف حساب=Party|نوع=Type|مبلغ کل به =Total amount in |مبلغ هدف به =Target amount in |مبلغ هر قسط به =Installment amount in |مبلغ این تسویه؛ حداکثر =This payment; at most |سقف بودجه به =Budget limit in |موجودی اولیه به =Opening balance in |مبلغ به =Amount in |به مبلغ=for|مبلغ=Amount|شرح=Note|تاریخ ثبت=Recorded|ساخت رسید ناموفق بود=Receipt failed|موجودی=Balance
پیوست=Attachment|مانده طلب‌ها=Owed to you|مانده بدهی‌ها=You owe|پرداخت‌شده=Paid|مانده بودجه=Budget left|مانده=Remaining|تسویه اشخاص=People settlement|ثبت تسویه ناموفق بود=Settlement failed|تسویه گروهی=Bulk settlement|تسویه=Settle|درآمد=Income|هزینه=Expense|خالص=Net|تعداد عملیات=Operations|بدون دسته‌بندی=Uncategorized|طلب‌های باز=Open receivables|بدهی‌های باز=Open debts
تاریخ,نوع,حساب,مبلغ,دسته‌بندی,توضیحات=Date,Type,Account,Amount,Category,Note|گزارش مالی=Financial report|بازه=Range|در بازه انتخاب‌شده تراکنشی ثبت نشده است.=No transactions in this range.|ساخت PDF ناموفق بود=PDF failed|بودجه ماهانه=Monthly budget|بودجه سالانه=Yearly budget|دسته‌بندی (خالی = بودجه کل)=Category (empty = total)|دسته‌بندی=Category|مصرف=Spent|عبور از سقف=Over limit|تاریخ هدف=Target date|افزودن به =Add to |دسته=Category
سررسید بعدی=Next due|در گردش مالی ثبت شود؟=be recorded?|ثبت ناموفق بود=Saving failed|هر ۱۲ ماه=Every 12 months|هر ۲ ماه=Every 2 months|هر ۳ ماه=Every 3 months|هر ۶ ماه=Every 6 months|هر ماه=Monthly|ذخیره ناموفق بود=Save failed|دریافتی=Received|پرداختی=Issued|تاریخ شمسی=Jalali date|تاریخ میلادی=Date|تاریخ صدور=Issue date|تاریخ قسط اول؛ مثال=First installment date, e.g.|سررسید=Due|بدون شماره=No number|بانک=Bank|وضعیت=Status|در انتظار=Pending|وصول شد=Collected|پرداخت شد=Paid|برگشت خورد=Bounced|باطل شد=Cancelled|همه=All| نتیجه= results|خطا در انجام عملیات=Operation failed|خطا=Error|هیچ موردی ثبت نشد=Nothing saved| مورد)= items)|بستانکار=Creditor|بدهکار=Debtor|قسط=Installment|تعیین رمز پشتیبان=Set backup password|رمز پشتیبان تعیین نشده است=Backup password not set|رمز پشتیبان وارد نشده است=Backup password not entered|اطلاعات بازیابی شد=Data restored|سند=Document|تاریخ=Date
خوراک=Food|حمل‌ونقل=Transport|مسکن=Housing|درمان=Health|خرید=Shopping|حقوق=Salary|قبض و خدمات=Bills|تومان=Toman|ریال=Rial""".split('|','\n').mapNotNull { val p=it.split("=",limit=2); if(p.size==2) p[0] to p[1] else null }.sortedByDescending { it.first.length } }
    private fun translate(s:String):String {
        if(!isEnglish()) return s
        var out=translateExact(s)
        if(out.any { it in '\u0621'..'\u064A' || it in '\u067E'..'\u06CC' }) phrases.forEach { out=out.replace(it.first,it.second) }
        return out
    }
    private fun translateExact(s:String):String {
        if(!isEnglish()) return s
        fun one(x:String):String { val k=x.trim(); val t=screenWords[k] ?: moreWords[k] ?: englishWords[k] ?: template(k) ?: return x; return x.replace(k,t) }
        val whole=one(s); if(whole!=s) return whole
        return s.split("\n").joinToString("\n") { line -> line.split(" · ").joinToString(" · ") { part -> part.split(": ").joinToString(": ") { one(it) } } }
    }
    private fun android.app.AlertDialog.Builder.showLocal()=show().also { d -> d.window?.decorView?.let { localizeView(it) } }
    private fun choices(items:List<String>)=object:ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,items) {
        override fun getView(position:Int,convertView:View?,parent:android.view.ViewGroup)=super.getView(position,convertView,parent).also { localizeView(it) }
        override fun getDropDownView(position:Int,convertView:View?,parent:android.view.ViewGroup)=super.getDropDownView(position,convertView,parent).also { localizeView(it) }
    }
    private fun AlertDialog.Builder.showL():AlertDialog = show().also { d -> d.window?.let { localizeView(it.decorView) } }
    private val vazir by lazy { Typeface.createFromAsset(assets,"vazirmatn.ttf") }
    private fun localizeView(v:View) {
        if(v is TextView) v.setTypeface(vazir,v.typeface?.style ?: Typeface.NORMAL)
        v.layoutDirection=if(isEnglish()) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
        if(isEnglish()) {
            if(v is EditText) v.hint=v.hint?.let { translate(it.toString()) }
            else if(v is TextView) v.text=translate(v.text.toString())
        }
        if(v is android.view.ViewGroup) for(i in 0 until v.childCount) localizeView(v.getChildAt(i))
    }
    private fun render(root:View) { setContentView(root); localizeView(root) }
    private fun showSettings() {
        val root=base("تنظیمات")
        body.addView(label("شخصی‌سازی NUVORO",19f).apply { typeface=Typeface.DEFAULT_BOLD })
        body.addView(label("تنظیمات را از بخش‌های جداگانه مدیریت کنید.",12f).apply { setTextColor(MUTED) })
        body.addView(space())
        body.addView(card().apply {
            addView(label("سبک ظاهری",14f).apply { typeface=Typeface.DEFAULT_BOLD })
            listOf(tr("رنگی","Colorful"),tr("مینیمال بانکی","Minimal bank"),tr("تیره و مدرن","Modern dark")).forEachIndexed { i,name ->
                val on=prefs.getInt("ui_style",0)==i
                addView(TextView(this@MainActivity).apply { text=if(on) "✓  $name" else name; textSize=15f; setTextColor(INK); setPadding(24,24,24,24); background=rounded(if(on) PALE else SURFACE,13f,if(on) GREEN else LINE)
                    setOnClickListener { if(!on) { prefs.edit().putInt("ui_style",i).apply(); reopenSettings=true; recreate() } } },LinearLayout.LayoutParams(-1,-2).apply { setMargins(0,6,0,6) })
            }
        })
        body.addView(space())
        body.addView(card().apply {
            addView(label("زبان برنامه",14f).apply { typeface=Typeface.DEFAULT_BOLD })
            val lang=Spinner(this@MainActivity)
            lang.adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,listOf("فارسی","English"))
            lang.setSelection(if(isEnglish()) 1 else 0); addView(lang)
            addView(btn("اعمال زبان") { prefs.edit().putString("language",if(lang.selectedItemPosition==1) "en" else "fa").apply(); showSettings() })
        })
        body.addView(space())
        body.addView(card().apply {
            val granted=checkSelfPermission(android.Manifest.permission.RECEIVE_SMS)==android.content.pm.PackageManager.PERMISSION_GRANTED
            val on=granted && SmsReceiver.enabled(this@MainActivity)
            addView(label("پیامک بانکی",14f).apply { typeface=Typeface.DEFAULT_BOLD })
            addView(label("پیامک واریز و برداشت روی همین گوشی خوانده می‌شود و بعد از تأیید شما ثبت می‌شود.",12f).apply { setTextColor(MUTED) })
            addView(btn(if(on) "خاموش‌کردن" else "فعال‌کردن") {
                if(on) {
                    SmsReceiver.setEnabled(this@MainActivity,false)
                    toast("دریافت پیامک بانکی غیرفعال شد")
                    showSettings()
                } else if(!granted) {
                    requestPermissions(arrayOf(android.Manifest.permission.RECEIVE_SMS),88)
                } else {
                    SmsReceiver.setEnabled(this@MainActivity,true)
                    toast("دریافت پیامک بانکی فعال شد")
                    showSettings()
                }
            })
        })
        body.addView(space())
        body.addView(card().apply {
            addView(label("واحد پول",14f).apply { typeface=Typeface.DEFAULT_BOLD })
            val pick=Spinner(this@MainActivity)
            pick.adapter=choices(currencies.map { if(isEnglish()) it.second else it.first })
            pick.setSelection(currency())
            addView(pick)
            addView(label("ریال و تومان خودکار تبدیل می‌شوند. برای ارزهای دیگر فقط نام واحد عوض می‌شود.",12f).apply { setTextColor(MUTED) })
            addView(btn("ذخیره واحد پول") { prefs.edit().putInt("currency",pick.selectedItemPosition).apply(); toast("تنظیمات ذخیره شد"); showSettings() })
        })
        body.addView(space())
        body.addView(card().apply {
            addView(label("تقویم",14f).apply { typeface=Typeface.DEFAULT_BOLD })
            val cal=Spinner(this@MainActivity)
            cal.adapter=choices(listOf("شمسی","میلادی"))
            cal.setSelection(if(isJalali()) 0 else 1)
            addView(cal)
            addView(btn("ذخیره تنظیمات") {
                prefs.edit().putString("calendar",if(cal.selectedItemPosition==0) "jalali" else "gregorian").apply()
                toast("تنظیمات ذخیره شد"); showSettings()
            })
        })
        body.addView(space())
        body.addView(label("مدیریت و امنیت",16f).apply { typeface=Typeface.DEFAULT_BOLD })
        addTileGrid(listOf(
            Triple("💳","کارت‌های بانکی") { showBankCards() },
            Triple("☁️","پشتیبان‌گیری") { showBackup() },
            Triple("🔐","امنیت و رمز ورود") { showSecurity() },
            Triple("⚙️","دسته‌بندی‌ها") { showCategories() },
            Triple("🔄","همگام‌سازی Google Drive") {
                AlertDialog.Builder(this)
                    .setTitle("اتصال Google Drive")
                    .setMessage("ذخیره‌سازی محلی فعال است. اتصال و همگام‌سازی ابری پس از ثبت OAuth Client اندروید و آزمایش رمزگذاری و بازیابی فعال می‌شود.")
                    .setPositiveButton("متوجه شدم", null).showL()
            }
        ))
        render(root)
    }
    private var editingCard:Long?=null
    private val bankBins=("603799=ملی;589210=سپه;627381=سپه;636949=سپه;639370=سپه;639599=سپه;505801=سپه;627648=توسعه صادرات;207177=توسعه صادرات;627961=صنعت و معدن;603770=کشاورزی;639217=کشاورزی;628023=مسکن;627760=پست بانک;502908=توسعه تعاون;"+
        "627412=اقتصاد نوین;622106=پارسیان;639194=پارسیان;627884=پارسیان;502229=پاسارگاد;639347=پاسارگاد;627488=کارآفرین;502910=کارآفرین;621986=سامان;639346=سینا;639607=سرمایه;636214=آینده;502806=شهر;504706=شهر;502938=دی;603769=صادرات;"+
        "610433=ملت;991975=ملت;627353=تجارت;585983=تجارت;589463=رفاه;505416=گردشگری;505785=ایران زمین;606373=مهر ایران;504172=بانک قرض الحسنه رسالت;585947=خاورمیانه")
        .split(";").associate { it.substringBefore("=") to it.substringAfter("=") }
    private fun bankOfCard(number:String)=bankBins[normalizeDigits(number).filter { it.isDigit() }.take(6)]
    // colours close to each bank's cards (not official artwork); dark enough for white text
    private fun bankShades(bank:String):IntArray {
        val (from,to)=listOf("ملی" to (0xFF0B3B7A to 0xFF8A6A12),"ملت" to (0xFF8E0E24 to 0xFFC4303F),"تجارت" to (0xFF123A72 to 0xFF2868A8),
            "صادرات" to (0xFF14235C to 0xFF3D4FA0),"سپه" to (0xFF5A3A0A to 0xFF9A6B14),"کشاورزی" to (0xFF14532D to 0xFF3F7D20),"مسکن" to (0xFF9A3412 to 0xFFC2620C),
            "سامان" to (0xFF045C84 to 0xFF0E8FB8),"پاسارگاد" to (0xFF1C1917 to 0xFF78601A),"پارسیان" to (0xFF5B1035 to 0xFF9D1D55),"رفاه" to (0xFF1E3A8A to 0xFF0F766E),
            "اقتصاد" to (0xFF4C1D95 to 0xFF7E22CE),"شهر" to (0xFF7F1D1D to 0xFFB91C1C),"آینده" to (0xFF5C2E0E to 0xFF92400E),"مهر" to (0xFF065F46 to 0xFF0D8A66),"رسالت" to (0xFF075985 to 0xFF1D4ED8))
            .firstOrNull { bank.contains(it.first) }?.second ?: (0xFF14213D to 0xFF24536A)
        return intArrayOf(from.toInt(),to.toInt())
    }
    private fun EditText.onText(action:(String)->Unit) = addTextChangedListener(object:android.text.TextWatcher {
        override fun beforeTextChanged(s:CharSequence?,a:Int,b:Int,c:Int) {}
        override fun onTextChanged(s:CharSequence?,a:Int,b:Int,c:Int) { action(s.toString()) }
        override fun afterTextChanged(e:android.text.Editable?) {}
    })
    private fun copyCard(number:String,iban:String,account:String,holder:String) {
        val items=listOf(tr("شماره کارت","Card number") to number,tr("شماره شبا","IBAN") to iban,tr("شماره حساب","Account number") to account,tr("نام صاحب کارت","Card holder") to holder).filter { it.second.isNotBlank() }
        val all=items.joinToString("\n") { "${it.first}: ${it.second}" }
        val titles=(items.map { it.first }+tr("همهٔ اطلاعات","Everything")).toTypedArray()
        AlertDialog.Builder(this).setTitle(tr("کدام کپی شود؟","Copy what?")).setItems(titles) { _,i ->
            val clipboard=getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("card",items.getOrNull(i)?.second ?: all)); toast(tr("کپی شد","Copied"))
        }.show()
    }
    private fun showBankCards() {
        val root=base(tr("کارت‌های بانکی","Bank cards"))
        body.addView(label(tr("همه کارت‌های بانکی شما در یک‌جا","Your cards, all in one place"),13f).apply { setTextColor(MUTED) })
        val cards=store.bankCards()
        if(editingCard!=null) { editingCard=null; pendingBankCardPhoto=null; cardExtra.fill(""); bankDraft=arrayOf("","","","","") }
        if(cards.isEmpty()) {
            body.addView(card(DEEP).apply { setPadding(20,22,20,22); addView(label("💳",28f).apply { setTextColor(Color.WHITE) }); addView(TextView(this@MainActivity).apply { text=tr("هنوز کارتی ثبت نکرده‌اید","No cards added yet"); textSize=17f; typeface=Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE) }); addView(TextView(this@MainActivity).apply { text=tr("اولین کارت خود را با دوربین اسکن کنید یا اطلاعات را دستی وارد کنید.","Scan your first card or enter details manually."); textSize=12f; setTextColor(0xFFB9C5D9.toInt()); setPadding(0,6,0,12) }) })
        }
        cards.forEachIndexed { index,c ->
            val shades=bankShades(c.bankName)
            val panel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(20,18,20,18); background=android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,shades).apply { cornerRadius=22f*resources.displayMetrics.density } }
            val top=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
            top.addView(TextView(this).apply { text=c.bankName; textSize=18f; typeface=Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE) },LinearLayout.LayoutParams(0,-2,1f))
            top.addView(TextView(this).apply { text="VISA / BANK"; textSize=10f; letterSpacing=.12f; setTextColor(0xFFBBD9E4.toInt()) })
            panel.addView(top)
            panel.addView(TextView(this).apply { text="▦"; textSize=23f; setTextColor(0xFFD5E6E9.toInt()); setPadding(0,14,0,5) })
            val digits=c.cardNumber.filter { it.isDigit() }
            panel.addView(TextView(this).apply { text=if(digits.isBlank()) "••••  ••••  ••••  ••••" else "\u202A"+digits.chunked(4).joinToString("  ")+"\u202C"; textSize=20f; letterSpacing=.08f; typeface=Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE) })
            if(c.expiry.isNotBlank()) panel.addView(TextView(this).apply {
                text="انقضا: \u202A${c.expiry}\u202C"
                textSize=13f; setTextColor(Color.WHITE); setPadding(0,10,0,0)
            })
            val bottom=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; setPadding(0,17,0,0) }
            bottom.addView(TextView(this).apply { text=if(c.cardName.isBlank()) tr("نام صاحب کارت ثبت نشده","Card holder not set") else "${tr("صاحب کارت","Card holder")}: ${c.cardName}"; textSize=12f; setTextColor(0xFFD5E2EE.toInt()) },LinearLayout.LayoutParams(0,-2,1f))
            bottom.addView(TextView(this).apply { text="NUVORO"; textSize=11f; typeface=Typeface.DEFAULT_BOLD; setTextColor(GREEN) })
            panel.addView(bottom)
            listOf(tr("شبا","IBAN") to c.iban,tr("حساب","Account") to c.accountNumber).filter { it.second.isNotBlank() }.forEach { (caption,value) ->
                panel.addView(TextView(this).apply { text="$caption: \u202A$value\u202C"; textSize=12f; setTextColor(Color.WHITE); setPadding(0,8,0,0) })
            }
            body.addView(panel); body.addView(space())
                        val actions=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
            actions.addView(btn(tr("کپی","Copy")) { copyCard(c.cardNumber,c.iban,c.accountNumber,c.cardName) },LinearLayout.LayoutParams(0,-2,1f))
            actions.addView(btn(tr("ویرایش","Edit")) {
                editingCard=c.id; pendingBankCardPhoto=c.imageUri?.let { android.net.Uri.parse(it) }
                cardExtra[0]=c.expiry
                bankDraft=arrayOf(c.bankName,c.cardName,c.cardNumber,c.iban,c.accountNumber); showAddBankCard()
            },LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=8 })
            actions.addView(btn(tr("حذف","Delete")) { AlertDialog.Builder(this).setMessage(tr("این کارت حذف شود؟","Delete this card?")).setNegativeButton(tr("لغو","Cancel"),null).setPositiveButton(tr("حذف","Delete")) { _,_->store.deleteBankCard(c.id); autoBackup(); showBankCards() }.showL() },LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=8 })
            body.addView(actions); body.addView(space())
        }
        body.addView(btn("＋  ${tr("افزودن کارت بانکی","Add bank card")}") { showAddBankCard() }); body.addView(space())
        body.addView(label(tr("اطلاعات کارت روی همین دستگاه و به‌صورت رمزگذاری‌شده نگهداری می‌شود.","Card details are encrypted and stored on this device."),11f).apply { setTextColor(MUTED) })
        render(root)
    }
    private fun beginCardCamera(bank:EditText,name:EditText,number:EditText,iban:EditText,account:EditText) {
        bankDraft=arrayOf(bank.text.toString(),name.text.toString(),number.text.toString(),iban.text.toString(),account.text.toString())
        try {
            val dir=File(filesDir,"cards").apply { mkdirs() }
            val file=File(dir,"bank-card-${System.currentTimeMillis()}.jpg")
            cameraOutputUri=FileProvider.getUriForFile(this,"$packageName.fileprovider",file)
            val intent=Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).putExtra(android.provider.MediaStore.EXTRA_OUTPUT,cameraOutputUri).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivityForResult(intent,captureBankCard)
        } catch(e:Exception) { toast(tr("دوربین در دسترس نیست: ${e.message}","Camera unavailable: ${e.message}")) }
    }
    private fun beginCardCrop(uri:Uri) {
        try {
            val dir=File(filesDir,"cards").apply { mkdirs() }; val out=File(dir,"card-crop-${System.currentTimeMillis()}.jpg")
            val options=UCrop.Options().apply { setFreeStyleCropEnabled(true); setHideBottomControls(false); setToolbarTitle(tr("تنظیم کادر کارت","Crop bank card")); setToolbarColor(DEEP); setStatusBarColor(DEEP); setToolbarWidgetColor(Color.WHITE); setDimmedLayerColor(0xCC101B35.toInt()) }
            UCrop.of(uri,Uri.fromFile(out)).withOptions(options).withAspectRatio(1.586f,1f).start(this,cropBankCard)
        } catch(e:Exception) { toast(tr("باز کردن ابزار برش ناموفق بود","Could not open crop tool")) }
    }
    private fun isValidCardLuhn(number:String):Boolean {
        if(number.length!=16 || !number.all { it in '0'..'9' }) return false
        var sum=0
        for(i in number.indices) {
            var digit=number[number.length-1-i]-'0'
            if(i%2==1) { digit*=2; if(digit>9) digit-=9 }
            sum+=digit
        }
        return sum%10==0
    }

    private fun extractCardNumber(ocrText:String):String? {
        val normalized=normalizeDigits(ocrText)
        val candidates=linkedSetOf<String>()
        val pattern=Regex("(?<![0-9])(?:[0-9][ \u00A0-]*?){16}(?![0-9])")
        // Scan individual OCR lines first to avoid combining unrelated numbers.
        normalized.lines().forEach { line ->
            pattern.findAll(line).forEach { m -> m.value.filter { it in '0'..'9' }.takeIf { it.length==16 }?.let(candidates::add) }
        }
        // Some card numbers are split into several OCR lines; also inspect text blocks as a fallback.
        pattern.findAll(normalized.replace('\n',' ')).forEach { m ->
            m.value.filter { it in '0'..'9' }.takeIf { it.length==16 }?.let(candidates::add)
        }
        return candidates.firstOrNull { isValidCardLuhn(it) }
    }

    private fun extractIranIban(ocrText:String):String? {
        val normalized=normalizeDigits(ocrText).uppercase(Locale.ROOT)
        val compact=normalized.replace(Regex("[^A-Z0-9]"),"")
        return Regex("IR[0-9]{24}").find(compact)?.value
    }

    private fun extractExpiry(ocrText:String):String? {
        val normalized=normalizeDigits(ocrText)
        // Common printed formats: MM/YY, MM/YYYY, and YYYY/MM (including Persian years).
        val monthFirst=Regex("(?<![0-9])(0?[1-9]|1[0-2])\\s*[/.-]\\s*([0-9]{2}|[0-9]{4})(?![0-9])")
        monthFirst.find(normalized)?.let { m ->
            val month=m.groupValues[1].padStart(2,'0')
            return "$month/${m.groupValues[2]}"
        }
        val yearFirst=Regex("(?<![0-9])([0-9]{4})\\s*[/.-]\\s*(0?[1-9]|1[0-2])(?![0-9])")
        yearFirst.find(normalized)?.let { m ->
            return "${m.groupValues[2].padStart(2,'0')}/${m.groupValues[1]}"
        }
        return null
    }

    // Only accept a holder name when OCR finds an explicit holder/name label.
    // This avoids mistaking a bank name, slogan, or unrelated text for a person's name.
    private fun extractCardHolder(ocrText:String):String? {
        val lines=ocrText.replace('：', ':').lines().map { it.trim() }.filter { it.isNotBlank() }
        val labels=listOf("نام صاحب کارت","نام دارنده کارت","صاحب کارت","دارنده کارت","card holder","cardholder","cardholder name")
        for(line in lines) {
            val lower=line.lowercase(Locale.ROOT)
            val label=labels.firstOrNull { lower.contains(it.lowercase(Locale.ROOT)) } ?: continue
            val labelIndex=line.indexOf(label, ignoreCase=true)
            val after= if(line.contains(':')) line.substringAfter(':').trim() else if(labelIndex>=0) line.substring(labelIndex+label.length).trim() else ""
            val candidate=after.trim('-', '–', ':', ' ')
            if(candidate.length>=4 && candidate.any { it.isLetter() } && candidate.none { it.isDigit() }) return candidate
        }
        return null
    }

    private fun readCardWithOcr(uri:Uri) {
        try {
            val image=InputImage.fromFilePath(this,uri)
            val recognizer=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            recognizer.process(image).addOnSuccessListener { result ->
                val vals=bankDraft.copyOf()
                val cardNumber=extractCardNumber(result.text)
                val iban=extractIranIban(result.text)
                val expiry=extractExpiry(result.text)
                val holder=extractCardHolder(result.text)
                if(cardNumber!=null) {
                    vals[2]=cardNumber
                    bankOfCard(cardNumber)?.let { vals[0]=it }
                }
                if(holder!=null) vals[1]=holder
                if(iban!=null) vals[3]=iban
                if(expiry!=null) cardExtra[0]=expiry
                pendingBankCardPhoto=uri
                bankDraft=vals
                showAddBankCard(vals)
                val detected=listOfNotNull(
                    cardNumber?.let { tr("شماره کارت","Card number") },
                    iban?.let { tr("شماره شبا","IBAN") },
                    expiry?.let { tr("تاریخ انقضا","Expiry date") },
                    holder?.let { tr("نام صاحب کارت","Card holder") },
                    cardNumber?.let { bankOfCard(it) }?.let { tr("نام بانک","Bank name") }
                )
                toast(if(detected.isNotEmpty()) tr("تشخیص داده شد: ${detected.joinToString("، ")}؛ لطفاً اطلاعات را بررسی کنید.","Detected: ${detected.joinToString(", ")}. Please verify the fields.") else tr("اطلاعات قابل‌اعتماد شناسایی نشد؛ لطفاً دستی وارد کنید.","No reliable card details detected. Please enter them manually."))
            }.addOnFailureListener { toast(tr("خواندن تصویر ناموفق بود. اطلاعات را دستی وارد کنید.","Could not read image. Enter details manually.")) }.addOnCompleteListener { recognizer.close() }
        } catch(e:Exception) { toast(tr("امکان پردازش تصویر وجود ندارد.","Unable to process image.")) }
    }
    private fun showAddBankCard(values:Array<String> = bankDraft) {
        val root=base(if(editingCard!=null) tr("ویرایش کارت بانکی","Edit bank card") else tr("افزودن کارت بانکی","Add bank card"))
        body.addView(label(tr("اسکن کارت","Scan your card"),17f).apply { typeface=Typeface.DEFAULT_BOLD })
        body.addView(label(tr("کارت را روی سطحی صاف و با نور مناسب قرار دهید. شماره کارت پس از اسکن قابل ویرایش است.","Place the card on a flat, well-lit surface. You can edit the detected number."),12f).apply { setTextColor(MUTED) })
        val bank=field(tr("نام بانک","Bank name")).apply { setText(values[0]) }
        val name=field(tr("نام صاحب کارت","Card holder")).apply { setText(values[1]) }
        val number=field(tr("شماره ۱۶ رقمی کارت","16-digit card number")).apply { setText(values[2]); inputType=android.text.InputType.TYPE_CLASS_NUMBER }
        val iban=field(tr("شماره شبا (اختیاری)","IBAN (optional)")).apply { setText(values[3]) }
        val account=field(tr("شماره حساب (اختیاری)","Account number (optional)")).apply { setText(values[4]) }
        number.onText { value ->
            val found=bankOfCard(value)
            if(found!=null && bank.text.toString()!=found) bank.setText(found)
        }
        val scan=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        scan.addView(btn("◎  ${tr("عکس‌برداری","Camera")}") { beginCardCamera(bank,name,number,iban,account) },LinearLayout.LayoutParams(0,-2,1f))
        scan.addView(btn("▧  ${tr("گالری","Gallery")}") { bankDraft=arrayOf(bank.text.toString(),name.text.toString(),number.text.toString(),iban.text.toString(),account.text.toString()); val i=Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE); startActivityForResult(i,pickBankCardPhoto) },LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=8 })
        body.addView(scan); body.addView(space())
        if(pendingBankCardPhoto!=null) { val preview=ImageView(this).apply { scaleType=ImageView.ScaleType.CENTER_CROP; setImageURI(pendingBankCardPhoto); background=rounded(PALE,14f) }; body.addView(preview,LinearLayout.LayoutParams(-1,(170*resources.displayMetrics.density).toInt())); body.addView(space()) }
        listOf(tr("نام بانک","Bank name") to bank,tr("نام صاحب کارت","Card holder") to name,tr("شماره کارت","Card number") to number,tr("شماره شبا","IBAN") to iban,tr("شماره حساب","Account number") to account).forEach { (caption,input)-> body.addView(label(caption,13f)); body.addView(input); body.addView(space()) }
        val expiry=keep(field(tr("تاریخ انقضا (ماه/سال)","Expiry (MM/YY)")),0)
        body.addView(expiry); body.addView(space())
        body.addView(btn(if(editingCard!=null) tr("ذخیره تغییرات","Save changes") else tr("ذخیره کارت","Save card")) { val digits=number.text.toString().filter{it.isDigit()}; if(bank.text.isBlank() || digits.length!=16) toast(tr("نام بانک و شماره کارت ۱۶ رقمی معتبر لازم است.","Enter a bank name and valid 16-digit card number.")) else { val photo=pendingBankCardPhoto?.toString(); val eId=editingCard
                val detectedBank=bankOfCard(digits)
                val finalBank=detectedBank ?: bank.text.toString().trim()
                if(eId!=null) store.updateBankCard(eId,finalBank,name.text.toString().trim(),digits,iban.text.toString().trim(),account.text.toString().trim(),photo,expiry.text.toString().trim())
                else store.addBankCard(finalBank,name.text.toString().trim(),digits,iban.text.toString().trim(),account.text.toString().trim(),photo,expiry.text.toString().trim())
                editingCard=null; cardExtra.fill(""); autoBackup(); pendingBankCardPhoto=null; bankDraft=arrayOf("","","","",""); showBankCards() } })
        render(root)
    }
    private fun normalizeDigits(input:String):String {
        val fa="۰۱۲۳۴۵۶۷۸۹"; val ar="٠١٢٣٤٥٦٧٨٩"
        return buildString(input.length) { input.forEach { ch ->
            val fi=fa.indexOf(ch); val ai=ar.indexOf(ch)
            append(if(fi>=0) ('0'.code+fi).toChar() else if(ai>=0) ('0'.code+ai).toChar() else ch)
        } }
    }
    private fun numberValue(input:String):Long? = normalizeDigits(input).replace(",","").replace("٬","").replace("،","").replace(" ","").trim().toLongOrNull()
    private fun integerValue(input:String):Int? = numberValue(input)?.takeIf { it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() }?.toInt()
    private fun todayGregorian()=java.text.SimpleDateFormat("yyyy-MM-dd",Locale.US).format(java.util.Date())
    private fun todayField():EditText=field("تاریخ").dated().apply { setText(dateFromStored(todayGregorian())) }
    // noon UTC keeps the chosen day in every local time zone; today keeps the real time
    private fun setRecordDate(table:String,input:EditText) {
        val day=runCatching { dateToStored(input.text.toString().trim()).replace('/','-') }.getOrNull() ?: return
        if(day.length==10 && day!=todayGregorian()) store.setLastCreated(table,"$day 12:00:00")
    }
    private fun EditText.dated():EditText { isFocusable=false; isCursorVisible=false; setOnClickListener { pickDate(this) }; return this }
    private fun pickDate(input:EditText) {
        fun iso(y:Int,m:Int,d:Int)=String.format(Locale.US,"%04d-%02d-%02d",y,m,d)
        fun parts(t:String)=normalizeDigits(t).replace('/','-').split("-").mapNotNull { it.trim().toIntOrNull() }
        val today=parts(dateFromStored(todayGregorian()))
        val start=parts(input.text.toString()).takeIf { it.size==3 && it[1] in 1..12 } ?: today
        var year=start[0]; var month=start[1]
        fun calendarOf(d:Int):java.util.Calendar {
            val g=parts(if(isJalali()) dateToStored(iso(year,month,d)) else iso(year,month,d))
            return java.util.GregorianCalendar(g[0],g[1]-1,g[2])
        }
        fun length():Int = if(!isJalali()) calendarOf(1).getActualMaximum(java.util.Calendar.DAY_OF_MONTH)
            else if(month<=6) 31 else if(month<=11) 30
            else if(parts(dateFromStored(dateToStored(iso(year,12,30)).replace('/','-')))==listOf(year,12,30)) 30 else 29
        val names=if(isEnglish()) (if(isJalali()) "Farvardin,Ordibehesht,Khordad,Tir,Mordad,Shahrivar,Mehr,Aban,Azar,Dey,Bahman,Esfand" else "January,February,March,April,May,June,July,August,September,October,November,December").split(",") else if(isJalali()) listOf("فروردین","اردیبهشت","خرداد","تیر","مرداد","شهریور","مهر","آبان","آذر","دی","بهمن","اسفند")
            else listOf("ژانویه","فوریه","مارس","آوریل","مه","ژوئن","ژوئیه","اوت","سپتامبر","اکتبر","نوامبر","دسامبر")
        val panel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(16,16,16,0); layoutDirection=if(isEnglish()) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL }
        val dialog=AlertDialog.Builder(this).setView(ScrollView(this).apply { addView(panel) }).setNegativeButton("لغو",null)
            .setNeutralButton("پاک کردن") { _,_ -> input.setText("") }.create()
        fun cell(t:String,color:Int,action:(()->Unit)?=null)=TextView(this).apply { text=t; textSize=15f; gravity=Gravity.CENTER; setTextColor(color); setPadding(0,22,0,22); if(action!=null) setOnClickListener { action() } }
        fun row(cells:List<View>)=LinearLayout(this).apply { cells.forEach { addView(it,LinearLayout.LayoutParams(0,-2,1f)) } }
        fun draw() {
            panel.removeAllViews()
            fun move(step:Int) { val total=year*12+month-1+step; year=total/12; month=total%12+1; draw() }
            panel.addView(row(listOf(cell(if(isEnglish()) "« Year" else "« سال",GREEN){ move(-12) },cell(if(isEnglish()) "‹ Month" else "‹ ماه",GREEN){ move(-1) },cell(if(isEnglish()) "Month ›" else "ماه ›",GREEN){ move(1) },cell(if(isEnglish()) "Year »" else "سال »",GREEN){ move(12) })))
            panel.addView(cell("${names[month-1]} $year",INK))
            panel.addView(row((if(isEnglish()) "Sa,Su,Mo,Tu,We,Th,Fr" else "ش,ی,د,س,چ,پ,ج").split(",").map { cell(it,MUTED) }))
            val offset=calendarOf(1).get(java.util.Calendar.DAY_OF_WEEK)%7
            val days=List(offset) { 0 }+(1..length()).toList()
            days.chunked(7).forEach { week ->
                panel.addView(row(List(7) { i ->
                    val d=week.getOrElse(i) { 0 }
                    if(d==0) cell("",INK) else cell(d.toString(),if(listOf(year,month,d)==today) RED else INK) { input.setText(iso(year,month,d)); dialog.dismiss() }
                }))
            }
        }
        draw(); dialog.show(); if(isEnglish()) dialog.window?.decorView?.let { localizeView(it) }
    }
    private fun dateToStored(input:String):String {
        val v=normalizeDigits(input).trim(); if(v.isBlank()||!isJalali()) return v
        return try {
            val a=Regex("[-/]").split(v).map{it.toInt()}
            if(a.size!=3) "" else {
                val converted=jalaliToGregorian(a[0],a[1],a[2])
                val roundTrip=gregorianToJalali(converted.substring(0,4).toInt(),converted.substring(5,7).toInt(),converted.substring(8,10).toInt())
                if(roundTrip=="%04d-%02d-%02d".format(Locale.US,a[0],a[1],a[2])) converted else ""
            }
        } catch (_:Exception) { "" }
    }
    private fun dateFromStored(input:String):String { if(input.isBlank()||!isJalali()) return input; return try { val a=normalizeDigits(input.take(10)).split("-").map{it.toInt()}; if(a.size!=3) input else gregorianToJalali(a[0],a[1],a[2]) } catch (_:Exception) { input } }
    private fun jalaliToGregorian(jy0:Int,jm:Int,jd:Int):String {
        require(jm in 1..12)
        val maxDay=if(jm<=6) 31 else if(jm<=11) 30 else 30
        require(jd in 1..maxDay)
        val jy=jy0+1595
        var days=-355668+365*jy+(jy/33)*8+((jy%33+3)/4)+jd+(if(jm<7) (jm-1)*31 else (jm-7)*30+186)
        var gy=400*(days/146097); days%=146097
        if(days>36524){gy+=100*((days-1)/36524);days=(days-1)%36524;if(days>=365) days++}
        gy+=4*(days/1461); days%=1461
        if(days>365){gy+=(days-1)/365;days=(days-1)%365}
        var gd=days+1
        val leap=(gy%4==0 && gy%100!=0)||gy%400==0
        val md=intArrayOf(31,if(leap)29 else 28,31,30,31,30,31,31,30,31,30,31)
        var gm=0
        while(gm<12 && gd>md[gm]) { gd-=md[gm];gm++ }
        return "%04d-%02d-%02d".format(Locale.US,gy,gm+1,gd)
    }
    private fun gregorianToJalali(gy0:Int,gm0:Int,gd:Int):String {
        require(gm0 in 1..12 && gd in 1..31)
        val gdm=intArrayOf(0,31,59,90,120,151,181,212,243,273,304,334)
        val gy=gy0-1600; val gm=gm0-1; val gday=gd-1
        var gDayNo=365*gy+(gy+3)/4-(gy+99)/100+(gy+399)/400+gdm[gm]+gday
        if(gm>1 && ((gy0%4==0 && gy0%100!=0)||gy0%400==0)) gDayNo++
        var jDayNo=gDayNo-79
        val jNp=jDayNo/12053; jDayNo%=12053
        var jy=979+33*jNp+4*(jDayNo/1461); jDayNo%=1461
        if(jDayNo>=366){jy+=(jDayNo-1)/365;jDayNo=(jDayNo-1)%365}
        val jm:Int; val jd:Int
        if(jDayNo<186){jm=1+jDayNo/31;jd=1+jDayNo%31} else {jm=7+(jDayNo-186)/30;jd=1+(jDayNo-186)%30}
        return "%04d-%02d-%02d".format(Locale.US,jy,jm,jd)
    }

    private fun rounded(color:Int, radius:Float=18f, stroke:Int?=null): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(color); cornerRadius=radius * resources.displayMetrics.density
            if(stroke!=null) setStroke((1*resources.displayMetrics.density).toInt(), stroke)
        }
    private fun hero():LinearLayout {
        val box=card()
        when(prefs.getInt("ui_style",0)) {
            0 -> { box.background=null; box.elevation=0f }
            2 -> box.background=rounded(SURFACE,18f,GREEN)
        }
        return box
    }
    private fun card(color:Int=SURFACE): LinearLayout = LinearLayout(this).apply {
        orientation=LinearLayout.VERTICAL; setPadding(16,12,16,12); background=rounded(color,18f,LINE)
    }
    private fun addTileGrid(items: List<Triple<String,String,()->Unit>>) {
        val d=resources.displayMetrics.density
        fun dp(v:Int)=(v*d).toInt()
        val group=card().apply { setPadding(dp(14),dp(4),dp(14),dp(4)) }
        items.forEachIndexed { i,item ->
            if(i>0) group.addView(View(this).apply { setBackgroundColor(LINE) },LinearLayout.LayoutParams(-1,dp(1)))
            val row=LinearLayout(this).apply { if(prefs.getInt("ui_style",0)==0) { background=rounded(PASTELS[i%4],14f); setPadding(dp(8),0,dp(8),0) }; gravity=Gravity.CENTER_VERTICAL; minimumHeight=dp(60); isClickable=true; isFocusable=true; setOnClickListener { item.third() } }
            row.addView(TextView(this).apply { text=item.first; textSize=18f; gravity=Gravity.CENTER; setTextColor(INK); background=rounded(PALE,12f) },LinearLayout.LayoutParams(dp(40),dp(40)))
            row.addView(TextView(this).apply { text=item.second; textSize=15f; setTextColor(INK); setPadding(dp(14),0,dp(14),0) },LinearLayout.LayoutParams(0,-2,1f))
            row.addView(TextView(this).apply { text=if(isEnglish()) "›" else "‹"; textSize=22f; setTextColor(MUTED) })
            group.addView(row)
        }
        body.addView(group)
        body.addView(View(this),LinearLayout.LayoutParams(1,dp(12)))
    }

    private fun base(title:String):LinearLayout {
        val outer=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setBackgroundColor(BG) }
        val header=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; setPadding(20,17,20,17); background=rounded(HEADER,0f) }
        val brand=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        brand.addView(TextView(this).apply { text="NUVORO"; textSize=12f; letterSpacing=.18f; setTextColor(GREEN); typeface=Typeface.DEFAULT_BOLD })
        brand.addView(TextView(this).apply { text=title; textSize=21f; setTextColor(INK); typeface=Typeface.DEFAULT_BOLD; setPadding(0,3,0,0) })
        header.addView(brand,LinearLayout.LayoutParams(0,-2,1f))
        if(unlocked && title!="خانه") header.addView(TextView(this).apply { text=if(isEnglish()) "←" else "→"; textSize=24f; gravity=Gravity.CENTER; setTextColor(INK); contentDescription=if(isEnglish()) "Back" else "برگشت"; setOnClickListener { goBack() } },LinearLayout.LayoutParams((48*resources.displayMetrics.density).toInt(),(48*resources.displayMetrics.density).toInt()))
        if(unlocked) {
            val seen=screenStack.indexOf(title)
            if(title=="خانه") screenStack.clear() else if(seen>=0) while(screenStack.size>seen) screenStack.removeAt(screenStack.lastIndex)
            screenStack.add(title)
        }
        outer.addView(header,LinearLayout.LayoutParams(-1,-2))
        val scroll=ScrollView(this).apply { clipToPadding=false; isFillViewport=true }
        body=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(16,18,16,24) }
        scroll.addView(body); outer.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        val nav=LinearLayout(this).apply { gravity=Gravity.CENTER; setPadding(7,8,7,8); setBackgroundColor(SURFACE); elevation=12f }
        val items=listOf("⌂\nخانه","▣\nحساب‌ها","＋\nثبت","◷\nتعهدات","•••\nبیشتر")
        items.forEachIndexed { i,s ->
            val active=i==when(title) {
                "خانه"->0
                "حساب‌ها و کیف پول","افزودن حساب","گردش مالی","عملیات گروهی",tr("کارت‌های بانکی","Bank cards"),tr("افزودن کارت بانکی","Add bank card")->1
                "ثبت عملیات مالی"->2
                "تعهدات","بدهی‌ها و طلب‌ها","ثبت طلب یا بدهی","مدیریت چک‌ها","وام و اقساط","پرداخت‌های تکرارشونده","اشخاص و طرف‌حساب‌ها","افزودن شخص","ثبت تراکنش","گردش حساب اشخاص","گردش حساب شخص"->3
                "امکانات بیشتر","تنظیمات","حساب کاربری","آموزش","انتقادات و پیشنهادات","امنیت برنامه","گزارش‌های مالی","مدیریت بودجه و پس‌انداز","دسته‌بندی‌های مالی","پشتیبان‌گیری و بازیابی","جست‌وجوی پیشرفته گردش مالی"->4
                else->-1
            }
            val b=TextView(this).apply { text=s; gravity=Gravity.CENTER; textSize=11f; setLineSpacing(2f,1f); typeface=Typeface.DEFAULT_BOLD; setTextColor(if(active) GREEN else MUTED); setPadding(3,9,3,9); background=if(active) rounded(PALE,15f) else rounded(SURFACE,15f); setOnClickListener { when(i){0->showHome();1->showAccounts();2->showFinanceEntry();3->showPlanning();else->showMore()} } }
            nav.addView(b,LinearLayout.LayoutParams(0,-2,1f))
        }
        if(unlocked) outer.addView(nav)
        currentScreen=title; return outer
    }
    private fun label(s:String,size:Float=15f):TextView=TextView(this).apply {
        text=s; textSize=size; setTextColor(INK); setPadding(2,7,2,7)
    }
    private fun btn(s:String, action:()->Unit)=TextView(this).apply {
        text=s; gravity=Gravity.CENTER; textSize=15f; typeface=Typeface.DEFAULT_BOLD; setTextColor(ON_ACCENT)
        setPadding(16,13,16,13); background=rounded(GREEN,14f); elevation=2f
        layoutParams=LinearLayout.LayoutParams(-1,-2).apply { setMargins(0,10,0,10) }
        setOnClickListener { action() }
    }
    private fun field(hint:String)=EditText(this).apply {
        this.hint=hint; textSize=15f; setSingleLine(true); setTextColor(INK); setHintTextColor(MUTED)
        setPadding(15,13,15,13); background=rounded(SURFACE,13f,LINE)
    }
    private fun autoBackup() {
        try { openFileOutput("automatic-backup.json", MODE_PRIVATE).bufferedWriter().use { it.write(store.exportJson(sealCards=true)) } } catch (_:Exception) {}
    }
    private fun savePin(pin:String) {
        val salt=ByteArray(16).also { SecureRandom().nextBytes(it) }
        val spec=PBEKeySpec(pin.toCharArray(),salt,150000,256)
        val hash=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        prefs.edit().putString("pin_salt",Base64.encodeToString(salt,Base64.NO_WRAP)).putString("pin_hash",Base64.encodeToString(hash,Base64.NO_WRAP)).apply()
    }
    private fun verifyPin(pin:String):Boolean {
        return try {
            val salt=Base64.decode(prefs.getString("pin_salt","")!!,Base64.NO_WRAP)
            val expected=Base64.decode(prefs.getString("pin_hash","")!!,Base64.NO_WRAP)
            val spec=PBEKeySpec(pin.toCharArray(),salt,150000,256)
            val actual=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            java.security.MessageDigest.isEqual(expected,actual)
        } catch(e:Exception) { false }
    }
    private fun showLock() {
        val density=resources.displayMetrics.density
        fun dp(v:Int)=(v*density).toInt()
        fun oval(fill:Int,stroke:Int)=android.graphics.drawable.GradientDrawable().apply { shape=android.graphics.drawable.GradientDrawable.OVAL; setColor(fill); setStroke(dp(1),stroke) }
        fun line(t:String,size:Float,color:Int)=TextView(this).apply { text=t; textSize=size; setTextColor(color); gravity=Gravity.CENTER; setPadding(0,dp(4),0,dp(4)) }
        val canUseFinger=android.os.Build.VERSION.SDK_INT>=28 && prefs.getBoolean("bio",false)
        var entered=""
        val dots=LinearLayout(this).apply { gravity=Gravity.CENTER }
        repeat(4) { dots.addView(View(this),LinearLayout.LayoutParams(dp(16),dp(16)).apply { setMargins(dp(9),0,dp(9),0) }) }
        fun paint() { for(i in 0 until 4) dots.getChildAt(i).background=if(i<entered.length) oval(GREEN,GREEN) else oval(SURFACE,MUTED) }
        val message=line("",13f,RED)
        fun press(k:String) {
            if(k=="⌫") entered=entered.dropLast(1)
            else if(entered.length<4) { entered+=k; message.text="" }
            paint()
            if(entered.length==4) {
                if(verifyPin(entered)) { unlocked=true; showHome() }
                else { entered=""; paint(); message.text=tr("رمز اشتباه است، دوباره وارد کنید","Wrong PIN, try again"); dots.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) }
            }
        }
        val pad=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        val rows=listOf(listOf("1","2","3"),listOf("4","5","6"),listOf("7","8","9"),listOf(if(canUseFinger) "☝" else "","0","⌫"))
        rows.forEach { keys ->
            pad.addView(LinearLayout(this).apply {
                gravity=Gravity.CENTER
                keys.forEach { k ->
                    val digit=k.length==1 && k[0].isDigit()
                    val label=if(digit && !isEnglish()) "۰۱۲۳۴۵۶۷۸۹"[k.toInt()].toString() else k
                    val key=line(label,26f,INK)
                    if(digit) key.background=oval(SURFACE,LINE)
                    if(k=="☝") key.contentDescription=tr("ورود با اثر انگشت","Fingerprint")
                    if(k.isNotEmpty()) key.setOnClickListener { if(k=="☝") fingerprint() else press(k) }
                    addView(key,LinearLayout.LayoutParams(dp(68),dp(68)).apply { setMargins(dp(14),dp(7),dp(14),dp(7)) })
                }
            })
        }
        val box=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER; setPadding(dp(16),dp(24),dp(16),dp(24))
            addView(line("🔒",34f,INK).apply { background=oval(PALE,GREEN) },LinearLayout.LayoutParams(dp(84),dp(84)))
            addView(line(tr("خوش آمدید","Welcome"),22f,INK).apply { setPadding(0,dp(18),0,0) })
            addView(line(tr("رمز چهاررقمی خود را وارد کنید","Enter your 4-digit PIN"),14f,MUTED))
            addView(dots,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(20) })
            addView(message)
            addView(pad,LinearLayout.LayoutParams(-2,-2).apply { topMargin=dp(12) })
        }
        paint()
        setContentView(ScrollView(this).apply { isFillViewport=true; setBackgroundColor(BG); addView(box) })
        localizeView(box)
        // the keypad and dots always run left to right, like a phone dialer
        dots.layoutDirection=View.LAYOUT_DIRECTION_LTR
        for(i in 0 until pad.childCount) pad.getChildAt(i).layoutDirection=View.LAYOUT_DIRECTION_LTR
        if(canUseFinger) fingerprint()
    }
    private val cardExtra=arrayOf("")
    private fun keep(input:EditText,i:Int)=input.apply {
        setText(cardExtra[i])
        addTextChangedListener(object:android.text.TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,a:Int,b:Int,c:Int) {}
            override fun onTextChanged(s:CharSequence?,a:Int,b:Int,c:Int) { cardExtra[i]=s.toString() }
            override fun afterTextChanged(e:android.text.Editable?) {}
        })
    }
    private fun editAccount(id:Long,name:String,balance:Long) {
        val n=field("نام حساب").apply { setText(name) }
        val b=field("موجودی فعلی").apply { inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED; setText(shown(balance).toString()) }
        val panel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(40,16,40,0); addView(label("نام حساب")); addView(n); addView(label("موجودی فعلی (${unitFa()})")); addView(b) }
        AlertDialog.Builder(this).setTitle("ویرایش حساب").setView(panel).setNegativeButton("لغو",null)
            .setPositiveButton("ذخیره") { _,_ -> val v=amountValue(b.text.toString()); if(n.text.isBlank()||v==null) toast("نام و موجودی معتبر وارد کنید") else { store.updateAccount(id,n.text.toString().trim(),v-balance); autoBackup(); showAccounts() } }
            .setNeutralButton("حذف حساب") { _,_ ->
                AlertDialog.Builder(this).setTitle("حذف «$name»؟").setMessage("حساب، موجودی و تراکنش‌هایش برای همیشه حذف می‌شود. موجودی حساب‌های دیگر تغییر نمی‌کند.").setNegativeButton("لغو",null)
                    .setPositiveButton("حذف") { _,_ -> try { store.deleteAccount(id); autoBackup() } catch(e:Exception) { toast("حذف ناموفق بود") }; showAccounts() }.showLocal()
            }.showLocal()
    }
    private fun fingerprint() {
        if(android.os.Build.VERSION.SDK_INT<28) return
        android.hardware.biometrics.BiometricPrompt.Builder(this).setTitle("ورود با اثر انگشت").setNegativeButton("ورود با رمز",mainExecutor) { _,_ -> }.build()
            .authenticate(android.os.CancellationSignal(),mainExecutor,object:android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result:android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) { unlocked=true; showHome() }
            })
    }
    private var avatarView:ImageView?=null
    private fun photoFile()=java.io.File(filesDir,"profile_photo")
    private fun loadAvatar(view:ImageView) {
        val bitmap=if(photoFile().exists()) android.graphics.BitmapFactory.decodeFile(photoFile().path,android.graphics.BitmapFactory.Options().apply { inSampleSize=4 }) else null
        if(bitmap!=null) view.setImageBitmap(bitmap) else view.setImageResource(android.R.drawable.ic_menu_myplaces)
    }
    private fun avatar()=ImageView(this).apply {
        scaleType=ImageView.ScaleType.CENTER_CROP; background=rounded(PALE,60f); clipToOutline=true; contentDescription="عکس کاربر"; loadAvatar(this)
    }
    private fun savePhoto(uri:android.net.Uri) {
        try {
            contentResolver.openInputStream(uri)?.use { input -> photoFile().outputStream().use { input.copyTo(it) } }
            avatarView?.let { loadAvatar(it) }
        } catch(e:Exception) { toast("عکس ذخیره نشد") }
    }
    // adds the profile inputs to a panel and returns the action that saves them
    private fun profileForm(panel:LinearLayout):()->Unit {
        val size=(96*resources.displayMetrics.density).toInt()
        val image=avatar(); avatarView=image
        panel.addView(image,LinearLayout.LayoutParams(size,size).apply { gravity=Gravity.CENTER_HORIZONTAL })
        panel.addView(btn("انتخاب عکس") { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"),7701) })
        val inputs=listOf("user_name" to "نام و نام خانوادگی","user_phone" to "شماره موبایل","user_email" to "ایمیل","user_job" to "شغل").map { (key,hint) ->
            val input=field(hint).apply { setText(prefs.getString(key,"")) }
            panel.addView(input); panel.addView(space()); key to input
        }
        return { val edit=prefs.edit(); inputs.forEach { (key,input) -> edit.putString(key,input.text.toString().trim()) }; edit.apply() }
    }
    private fun showProfile() {
        val root=base("حساب کاربری")
        val save=profileForm(body)
        body.addView(btn("ذخیره") { save(); toast("ذخیره شد"); showHome() })
        render(root)
    }
    private fun showSetup(step:Int) {
        val panel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(40,60,40,40) }
        fun title(t:String)=panel.addView(label(t,22f).apply { gravity=Gravity.CENTER; setPadding(0,16,0,24) })
        fun text(t:String)=panel.addView(label(t,15f).apply { gravity=Gravity.CENTER; setTextColor(MUTED); setPadding(0,0,0,40) })
        fun next(t:String,action:()->Unit) { panel.addView(space()); panel.addView(btn(t) { action() }) }
        if(step<0) {
            val phone=if(Locale.getDefault().language=="fa") "fa" else "en"
            val current=prefs.getString("language",null) ?: phone
            title("زبان / Language")
            listOf("fa" to "فارسی","en" to "English").sortedBy { it.first!=current }.forEach { (code,name) ->
                panel.addView(btn(name) {
                    val edit=prefs.edit().putString("language",code)
                    if(!prefs.contains("calendar")) edit.putString("calendar",if(code=="fa") "jalali" else "gregorian")
                    if(!prefs.contains("currency")) edit.putInt("currency",if(code=="fa") 0 else 2)
                    edit.apply(); showSetup(0)
                }); panel.addView(space())
            }
            setContentView(ScrollView(this).apply { setBackgroundColor(BG); addView(panel) }); return
        } else if(step==0) {
            title("تنظیمات اولیه")
            fun choice(name:String,items:List<String>,selected:Int)=Spinner(this).also { panel.addView(label(name)); it.adapter=choices(items); it.setSelection(selected); panel.addView(it); panel.addView(space()) }
            val calendar=choice("تقویم",listOf("شمسی","میلادی"),if(isJalali()) 0 else 1)
            val money=choice("واحد پول",currencies.map { it.first },currency())
            val style=choice("سبک ظاهری (بعد از پایان اعمال می‌شود)",listOf("رنگی","مینیمال بانکی","تیره و مدرن"),prefs.getInt("ui_style",0))
            next("ادامه") {
                prefs.edit().putString("calendar",if(calendar.selectedItemPosition==0) "jalali" else "gregorian").putInt("currency",money.selectedItemPosition).putInt("ui_style",style.selectedItemPosition).apply()
                showSetup(step+1)
            }
        } else {
            title("مشخصات شما"); text("همه اختیاری‌اند و روی همین گوشی می‌مانند.")
            val save=profileForm(panel)
            next("شروع") {
                save(); val changed=prefs.getInt("ui_style",0)
                prefs.edit().putBoolean("onboarded",true).apply()
                if(changed==0) { showHome(); showTour(0) } else { prefs.edit().putBoolean("tour",true).apply(); recreate() }
            }
        }
        render(ScrollView(this).apply { setBackgroundColor(BG); addView(panel) })
    }
    private var smsAmount:String?=null
    private var smsPending:String?=null
    private fun showSmsInbox() {
        val root=base("پیامک‌های بانکی")
        val list=SmsReceiver.pending(this)
        if(list.length()==0) body.addView(label(tr("پیامکی در انتظار تأیید نیست.","No bank messages are waiting for review.")))
        for(i in list.length()-1 downTo 0) {
            val item=list.optJSONObject(i) ?: continue
            val id=item.optString("id")
            val kind=item.optString("kind","هزینه")
            val amount=item.optLong("amount",0L)
            if(id.isBlank() || amount<=0) continue
            body.addView(card().apply {
                addView(label(kind+" · "+money(amount),16f))
                val received=item.optLong("received_at",0L)
                if(received>0) addView(label(java.text.SimpleDateFormat("yyyy/MM/dd  HH:mm",Locale.getDefault()).format(java.util.Date(received)),11f).apply { setTextColor(MUTED) })
                addView(label(item.optString("text"),12f).apply { setTextColor(MUTED) })
                addView(btn(tr("بررسی و ثبت","Review and save")) { smsAmount=shown(amount).toString(); smsPending=id; showFinanceEntry(kind=kind) })
                addView(btn(tr("نادیده گرفتن","Dismiss")) { SmsReceiver.remove(this@MainActivity,id); showSmsInbox() })
            }); body.addView(space())
        }
        render(root)
    }
    private fun showHelp() { showHome(); showTour(0) }
    // coach marks drawn over the home screen, each arrow pointing at its bottom tab
    private fun showTour(i:Int) {
        val d=resources.displayMetrics.density
        fun dp(v:Int)=(v*d).toInt()
        val steps=listOf(
            "خانه" to "موجودی، میانبرها و آخرین تراکنش‌ها را اینجا می‌بینید." to ("Home" to "Your balance, shortcuts and latest transactions."),
            "حساب‌ها" to "اول حساب‌ها و کارت‌هایتان را اینجا اضافه کنید." to ("Accounts" to "Start by adding your accounts and cards here."),
            "ثبت" to "هزینه، درآمد یا انتقال تازه را اینجا وارد کنید." to ("Add" to "Record an expense, income or transfer."),
            "تعهدات" to "بدهی، طلب، چک و اقساط را پیگیری کنید." to ("Dues" to "Track debts, checks and installments."),
            "بیشتر" to "گزارش، پشتیبان، رمز و تنظیمات اینجاست." to ("More" to "Reports, backup, PIN and settings."))
        val (head,body)=if(isEnglish()) steps[i].second else steps[i].first
        val overlay=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; gravity=Gravity.BOTTOM; isClickable=true; setBackgroundColor(0xB3000000.toInt()) }
        fun close() { (overlay.parent as? android.view.ViewGroup)?.removeView(overlay) }
        val bubble=card().apply {
            setPadding(dp(18),dp(14),dp(18),dp(14))
            addView(label(head,19f)); addView(label(body,14f).apply { setTextColor(MUTED) })
            addView(label("${i+1} / ${steps.size}",12f).apply { setTextColor(MUTED) })
            addView(btn(if(i<steps.lastIndex) tr("بعدی","Next") else tr("متوجه شدم","Got it")) { close(); if(i<steps.lastIndex) showTour(i+1) })
            if(i<steps.lastIndex) addView(label(tr("رد کردن","Skip"),13f).apply { gravity=Gravity.CENTER; setPadding(0,dp(12),0,0); setTextColor(MUTED); setOnClickListener { close() } })
        }
        overlay.addView(bubble,LinearLayout.LayoutParams(-1,-2).apply { setMargins(dp(16),0,dp(16),dp(4)) })
        val arrows=LinearLayout(this)
        repeat(5) { n -> arrows.addView(TextView(this).apply { text=if(n==i) "▼" else ""; textSize=26f; gravity=Gravity.CENTER; setTextColor(Color.WHITE) },LinearLayout.LayoutParams(0,-2,1f)) }
        overlay.addView(arrows,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(70) })
        addContentView(overlay,android.view.ViewGroup.LayoutParams(-1,-1))
        localizeView(overlay)
    }
    private fun showFeedback() {
        val root=base("انتقادات و پیشنهادات")
        body.addView(label("پیام شما در تلگرام برای @Ho3einyyy آماده می‌شود؛ آنجا دکمهٔ ارسال را بزنید.",13f).apply { setTextColor(MUTED) })
        val input=field("نظر، ایراد یا پیشنهاد شما").apply { minLines=5; gravity=Gravity.TOP }
        body.addView(input); body.addView(space())
        body.addView(btn("ارسال در تلگرام") {
            val message=input.text.toString().trim()
            if(message.isBlank()) toast("متن را بنویسید") else {
                val clipboard=getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("feedback",message))
                try {
                    startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse("tg://resolve?domain=Ho3einyyy&text="+android.net.Uri.encode(message))))
                    toast("متن کپی هم شد؛ اگر در تلگرام نیامد، آن را بچسبانید")
                } catch(e:android.content.ActivityNotFoundException) {
                    toast("تلگرام پیدا نشد. متن کپی شد؛ برای @Ho3einyyy بفرستید")
                }
            }
        })
        render(root)
    }
    private fun showSecurity() {
        val root=base("امنیت برنامه")
        body.addView(label("برای محافظت از دفتر حساب، یک رمز چهاررقمی تعیین کنید."))
        val pin=field("رمز چهاررقمی جدید").apply { inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD }
        body.addView(pin)
        body.addView(btn("ذخیره رمز") {
            val value=pin.text.toString()
            if(!value.matches(Regex("\\d{4}"))) toast("رمز باید دقیقاً چهار رقم باشد")
            else { savePin(value); unlocked=true; toast("رمز ورود به‌صورت هش‌شده ذخیره شد"); showHome() }
        })
        if(android.os.Build.VERSION.SDK_INT>=28 && !prefs.getString("pin_hash",null).isNullOrBlank()) {
            val on=prefs.getBoolean("bio",false)
            body.addView(btn(if(on) "خاموش‌کردن اثر انگشت" else "فعال‌کردن اثر انگشت") { prefs.edit().putBoolean("bio",!on).apply(); showSecurity() })
        }
        body.addView(btn("غیرفعال‌کردن رمز") { prefs.edit().remove("pin").remove("pin_hash").remove("pin_salt").apply(); toast("قفل غیرفعال شد"); showHome() })
        render(root)
    }
    private fun showHistory(person:Long?=null) {
        val root=base(if(person==null) "گردش حساب اشخاص" else "گردش حساب شخص")
        val rows=store.transactionRows(person)
        if(rows.isEmpty()) body.addView(label("تراکنشی ثبت نشده است."))
        rows.forEach { tx ->
            val card=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(12,8,12,8); background=rounded(PALE,16f) }
            card.addView(label(tx.personName,16f))
            card.addView(label("${txRowLabel(tx.kind)} · ${money(tx.amount)}",15f).apply { setTextColor(txRowColor(tx.kind)); typeface=Typeface.DEFAULT_BOLD })
            if(tx.note.isNotBlank()) card.addView(label(tx.note,13f))
            card.addView(label(stamp(tx.created),11f).apply { setTextColor(MUTED) })
            val actions=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
            val edit=Button(this).apply { text="ویرایش"; setOnClickListener { editTransaction(tx) } }
            val del=Button(this).apply { text="حذف"; setOnClickListener {
                AlertDialog.Builder(this@MainActivity).setTitle("حذف تراکنش").setMessage("این تراکنش حذف شود؟")
                    .setNegativeButton("انصراف",null).setPositiveButton("حذف") { _,_ -> store.deleteTx(tx.id); autoBackup(); showHistory(person) }.showL()
            } }
            val pdf=Button(this).apply { text="رسید PDF"; setOnClickListener { createReceipt(tx) } }
            actions.addView(edit,LinearLayout.LayoutParams(0,-2,1f)); actions.addView(del,LinearLayout.LayoutParams(0,-2,1f)); actions.addView(pdf,LinearLayout.LayoutParams(0,-2,1f))
            card.addView(actions); body.addView(card); body.addView(space())
        }
        render(root)
    }
    private fun editTransaction(tx:Store.TxRow) {
        if(tx.kind.startsWith("تسویه")) { toast("ردیف تسویه قابل ویرایش نیست"); return }
        val ps=store.people(); if(ps.isEmpty()) return
        val panel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(20,8,20,0) }
        val who=Spinner(this); who.adapter=choices(ps.map{it.second})
        who.setSelection(ps.indexOfFirst{it.first==tx.personId}.coerceAtLeast(0))
        val kind=Spinner(this); kind.adapter=choices(listOf("بدهکاری","بستانکاری")); kind.setSelection(if(tx.kind=="بستانکاری") 1 else 0)
        val amount=field("مبلغ").apply { setText(shown(tx.amount).toString()); inputType=android.text.InputType.TYPE_CLASS_NUMBER }
        val note=field("شرح").apply { setText(tx.note) }
        panel.addView(label("طرف حساب")); panel.addView(who); panel.addView(label("نوع")); panel.addView(kind); panel.addView(label("مبلغ")); panel.addView(amount); panel.addView(label("شرح")); panel.addView(note)
        AlertDialog.Builder(this).setTitle("ویرایش تراکنش").setView(panel)
            .setNegativeButton("انصراف",null).setPositiveButton("ذخیره") { _,_ ->
                val n=amountValue(amount.text.toString())
                if(n==null || n<=0) toast("مبلغ معتبر وارد کنید") else { store.updateTx(tx.id,ps[who.selectedItemPosition].first,n,kind.selectedItem.toString(),note.text.toString()); autoBackup(); showHistory() }
            }.showL()
    }
    private fun createReceipt(tx:Store.TxRow) {
        try {
            val doc=android.graphics.pdf.PdfDocument()
            val page=doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(595,842,1).create())
            val paint=android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color=Color.BLACK; textSize=17f }
            val lines=listOf("رسید تراکنش · NUVORO","طرف حساب: ${tx.personName}","نوع: ${tx.kind}","مبلغ: ${money(tx.amount)}","شرح: ${tx.note}","تاریخ ثبت: ${stamp(tx.created)}")
            var y=75f
            lines.forEachIndexed { index,line ->
                paint.typeface=if(index==0) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                val layout=android.text.StaticLayout.Builder.obtain(line,0,line.length,paint,510)
                    .setAlignment(android.text.Layout.Alignment.ALIGN_NORMAL)
                    .setTextDirection(android.text.TextDirectionHeuristics.FIRSTSTRONG_RTL)
                    .setIncludePad(false).build()
                page.canvas.save(); page.canvas.translate(42f,y); layout.draw(page.canvas); page.canvas.restore()
                y+=layout.height+34f
            }
            doc.finishPage(page)
            val bytes=java.io.ByteArrayOutputStream(); doc.writeTo(bytes); doc.close()
            val intent=Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf")
                .putExtra(Intent.EXTRA_TITLE,"nuvoro-receipt-${tx.id}.pdf")
            pendingPdf=bytes.toByteArray(); startActivityForResult(intent,4103)
        } catch(e:Exception) { toast("ساخت رسید ناموفق بود: ${e.message}") }
    }

    private fun showAccounts() {
        val root=base("حساب‌ها و کیف پول")
        body.addView(label("موجودی تمام حساب‌ها",16f))
        val waiting=SmsReceiver.pending(this).length()
        if(waiting>0) { body.addView(btn(tr("پیامک بانکی منتظر تأیید: ","Bank SMS to review: ")+waiting) { showSmsInbox() }); body.addView(space()) }
        val userName=prefs.getString("user_name","").orEmpty()
        if(userName.isNotBlank()) {
            val sizePx=(44*resources.displayMetrics.density).toInt()
            body.addView(LinearLayout(this).apply {
                gravity=Gravity.CENTER_VERTICAL; setOnClickListener { showProfile() }
                addView(avatar(),LinearLayout.LayoutParams(sizePx,sizePx))
                addView(label("سلام، $userName",15f).apply { typeface=Typeface.DEFAULT_BOLD; setPadding(26,0,26,0) })
            }); body.addView(space())
        }
        body.addView(hero().apply { addView(TextView(this@MainActivity).apply { text=money(store.accountTotal()); textSize=24f; typeface=Typeface.DEFAULT_BOLD; setTextColor(HERO_TEXT) }) })
        body.addView(space())
        addTileGrid(listOf(Triple("💳","کارت‌های بانکی") { showBankCards() },Triple("📒","همه تراکنش‌ها") { showFinanceHistory() },Triple("⇄","انتقال") { showFinanceEntry(kind="انتقال") },Triple("⇉","انتقال گروهی") { showBulkOperations() }))
        body.addView(btn("＋ افزودن حساب جدید") { showAddAccount() })
        store.accounts().forEach { a ->
            body.addView(space()); body.addView(card().apply {
                addView(label(a.name,17f).apply { typeface=Typeface.DEFAULT_BOLD })
                addView(label("${a.type} · موجودی: ${money(a.balance)}",14f).apply { setTextColor(if(a.balance>=0) GREEN else RED) })
                addView(btn("ثبت عملیات برای این حساب") { showFinanceEntry(a.id) })
                addView(btn("ویرایش / حذف حساب") { editAccount(a.id,a.name,a.balance) })
            })
        }
        
        
        render(root)
    }
    private fun showAddAccount() {
        val root=base("افزودن حساب")
        val name=field("نام حساب؛ مثلاً بانک ملت")
        val type=Spinner(this).apply { adapter=choices(listOf("بانکی","نقدی","کیف پول","پس‌انداز","سایر")) }
        val opening=field("موجودی اولیه به ${unitFa()}").apply { inputType=android.text.InputType.TYPE_CLASS_NUMBER }
        body.addView(label("نام حساب")); body.addView(name); body.addView(label("نوع حساب")); body.addView(type); body.addView(label("موجودی اولیه")); body.addView(opening)
        body.addView(btn("ذخیره حساب") {
            val n=name.text.toString().trim(); val raw=opening.text.toString().trim(); val v=if(raw.isBlank()) 0L else amountValue(raw)
            if(n.isBlank()||v==null||v<0) toast("نام و موجودی معتبر وارد کنید") else { store.addAccount(n,type.selectedItem.toString(),v); autoBackup(); showAccounts() }
        })
        render(root)
    }
    private fun categoryIcon(c:String)=when(c) {
        "خوراک"->"🍽️"; "حمل\u200Cونقل"->"🚕"; "مسکن"->"🏠"; "درمان"->"💊"; "خرید"->"🛒"; "حقوق"->"💰"; "قبض و خدمات"->"🧾"; "سایر"->"✨"; else->"🏷️"
    }
    private fun showFinanceEntry(preselect:Long?=null,kind:String="هزینه") {
        val root=base("ثبت عملیات مالی")
        val list=store.accounts(); if(list.isEmpty()) { body.addView(btn("افزودن حساب") { showAddAccount() }); render(root); return }
        val density=resources.displayMetrics.density
        fun dp(v:Int)=(v*density).toInt()
        var type=kind
        fun tint()=when(type) { "درآمد"->0xFF159E7A.toInt(); "انتقال"->0xFF3D6FE0.toInt(); else->RED }
        fun full(top:Int=0)=LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(top) }
        fun boxed():LinearLayout=card().apply { setPadding(dp(16),dp(14),dp(16),dp(14)) }
        fun caption(t:String)=TextView(this).apply { text=t; textSize=13f; setTextColor(MUTED); setPadding(0,0,0,dp(8)) }
        fun picker(spinner:Spinner)=LinearLayout(this).apply { background=rounded(BG,14f,LINE); setPadding(dp(6),dp(2),dp(6),dp(2)); addView(spinner,LinearLayout.LayoutParams(-1,dp(46))) }
        fun input(hint:String)=field(hint).apply { background=rounded(BG,14f,LINE); setPadding(dp(14),dp(12),dp(14),dp(12)) }
        val account=Spinner(this).apply { adapter=choices(list.map{it.name}); if(preselect!=null) setSelection(list.indexOfFirst{it.id==preselect}.coerceAtLeast(0)) }
        val target=Spinner(this).apply { adapter=choices(list.map{it.name}); if(list.size>1) setSelection(if(account.selectedItemPosition==0) 1 else 0) }
        val amount=EditText(this).apply { hint="۰"; inputType=android.text.InputType.TYPE_CLASS_NUMBER; textSize=36f; typeface=Typeface.DEFAULT_BOLD; gravity=Gravity.CENTER; setSingleLine(true); background=null; setHintTextColor(MUTED) }
        val preview=TextView(this).apply { text=unit(); textSize=13f; gravity=Gravity.CENTER; setTextColor(MUTED) }
        amount.addTextChangedListener(object:android.text.TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) { preview.text=amountValue(s.toString())?.let { money(it) } ?: unit() }
            override fun afterTextChanged(s:android.text.Editable?) {}
        })
        val category=input(tr("یا دستهٔ دلخواه بنویسید","Or type a category"))
        val note=input("توضیحات (اختیاری)").apply { background=rounded(SURFACE,14f,LINE) }
        val chips=mutableListOf<Pair<String,View>>()
        fun mark() { chips.forEach { (name,chip) -> val on=category.text.toString()==name; chip.background=rounded(if(on) PALE else BG,14f,if(on) tint() else LINE) } }
        val categoryCard=boxed().apply {
            addView(caption(tr("دسته‌بندی","Category")))
            store.categories().filter { it!="تسویه اشخاص" }.chunked(4).forEach { part ->
                addView(LinearLayout(this@MainActivity).apply {
                    part.forEach { name ->
                        val chip=TextView(this@MainActivity).apply { text="${categoryIcon(name)}\n$name"; textSize=12f; gravity=Gravity.CENTER; setTextColor(INK); setPadding(dp(2),dp(6),dp(2),dp(6)); setOnClickListener { category.setText(name); mark() } }
                        chips.add(name to chip)
                        addView(chip,LinearLayout.LayoutParams(0,dp(70),1f).apply { setMargins(dp(3),dp(3),dp(3),dp(3)) })
                    }
                    repeat(4-part.size) { addView(View(this@MainActivity),LinearLayout.LayoutParams(0,1,1f).apply { setMargins(dp(3),0,dp(3),0) }) }
                })
            }
            addView(category,full(10))
        }
        val fromLabel=caption(""); val toLabel=caption(tr("به حساب","To account")); val toBox=picker(target)
        val accountCard=boxed().apply { addView(fromLabel); addView(picker(account),full()); addView(toLabel,full(12)); addView(toBox,full()) }
        val entryDate=todayField()
        smsAmount?.let { amount.setText(it) }; smsAmount=null
        val smsId=smsPending; smsPending=null
        val save=btn("ثبت") {
            val value=amountValue(amount.text.toString()); val from=list[account.selectedItemPosition].id; val to=if(type=="انتقال") list[target.selectedItemPosition].id else null
            if(value==null||value<=0) toast("مبلغ معتبر وارد کنید") else if(type=="انتقال"&&from==to) toast("حساب مبدا و مقصد باید متفاوت باشند") else { store.addEntry(from,to,value,type,if(type=="انتقال") "" else category.text.toString().trim(),note.text.toString().trim()); setRecordDate("entries",entryDate); smsId?.let { SmsReceiver.remove(this,it) }; autoBackup(); toast("عملیات مالی ثبت شد"); showHome() }
        }.apply { setTextColor(Color.WHITE); textSize=17f; setPadding(dp(16),dp(15),dp(16),dp(15)) }
        val kinds=listOf("هزینه","درآمد","انتقال")
        val segments=LinearLayout(this).apply { background=rounded(SURFACE,18f,LINE); setPadding(dp(4),dp(4),dp(4),dp(4)) }
        fun refresh() {
            kinds.forEachIndexed { i,name -> val on=name==type; val segment=segments.getChildAt(i) as TextView; segment.setTextColor(if(on) Color.WHITE else MUTED); segment.background=if(on) rounded(tint(),14f) else null }
            val extra=if(type=="انتقال") View.VISIBLE else View.GONE
            toLabel.visibility=extra; toBox.visibility=extra
            categoryCard.visibility=if(type=="انتقال") View.GONE else View.VISIBLE
            fromLabel.text=when(type) { "درآمد"->tr("واریز به","Deposit to"); "انتقال"->tr("از حساب","From account"); else->tr("پرداخت از","Pay from") }
            save.text=when(type) { "درآمد"->tr("ثبت درآمد","Save income"); "انتقال"->tr("ثبت انتقال","Save transfer"); else->tr("ثبت هزینه","Save expense") }
            save.background=rounded(tint(),16f); amount.setTextColor(tint()); mark()
        }
        kinds.forEach { name -> segments.addView(TextView(this).apply { text=name; textSize=15f; typeface=Typeface.DEFAULT_BOLD; gravity=Gravity.CENTER; setOnClickListener { type=name; refresh() } },LinearLayout.LayoutParams(0,dp(44),1f)) }
        body.addView(segments,full())
        body.addView(boxed().apply { addView(caption(tr("مبلغ","Amount")).apply { gravity=Gravity.CENTER },full()); addView(amount,full()); addView(preview,full()) },full(12))
        body.addView(categoryCard,full(12))
        body.addView(accountCard,full(12))
        body.addView(note,full(12))
        body.addView(entryDate,full(12))
        body.addView(save,full(16))
        refresh()
        render(root)
    }
    private fun editFinanceEntry(e:Store.EntryRow) {
        val asList=store.accounts(); if(asList.isEmpty()) return
        val panel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(18,8,18,0) }
        val account=Spinner(this).apply { adapter=choices(asList.map{it.name}); setSelection(asList.indexOfFirst{it.id==e.accountId}.coerceAtLeast(0)) }
        val kind=Spinner(this).apply { adapter=choices(listOf("درآمد","هزینه","انتقال")); setSelection(listOf("درآمد","هزینه","انتقال").indexOf(e.kind).coerceAtLeast(0)) }
        val target=Spinner(this).apply { adapter=choices(asList.map{it.name}); setSelection(asList.indexOfFirst{it.id==e.targetId}.coerceAtLeast(0)) }
        val amount=field("مبلغ").apply { setText(shown(e.amount).toString()); inputType=android.text.InputType.TYPE_CLASS_NUMBER }
        val category=field("دسته‌بندی").apply { setText(e.category) }; val note=field("توضیحات").apply { setText(e.note) }
        panel.addView(label("حساب")); panel.addView(account); panel.addView(label("نوع")); panel.addView(kind); val targetLabel=label("مقصد انتقال"); panel.addView(targetLabel); panel.addView(target);
        kind.onItemSelectedListener=object:AdapterView.OnItemSelectedListener { override fun onItemSelected(p:AdapterView<*>?,v:View?,position:Int,id:Long) { val show=if(position==2) View.VISIBLE else View.GONE; target.visibility=show; targetLabel.visibility=show }; override fun onNothingSelected(p:AdapterView<*>?) {} }
         panel.addView(label("مبلغ")); panel.addView(amount); panel.addView(label("دسته‌بندی")); panel.addView(category); panel.addView(label("توضیحات")); panel.addView(note)
        AlertDialog.Builder(this).setTitle("ویرایش عملیات مالی").setView(panel).setNegativeButton("انصراف",null).setPositiveButton("ذخیره") { _,_ ->
            val value=amountValue(amount.text.toString()); val k=kind.selectedItem.toString(); val from=asList[account.selectedItemPosition].id; val to=if(k=="انتقال") asList[target.selectedItemPosition].id else null
            if(value==null||value<=0) toast("مبلغ معتبر وارد کنید") else if(k=="انتقال"&&from==to) toast("حساب مبدا و مقصد باید متفاوت باشند") else { store.updateEntry(e.id,from,to,value,k,category.text.toString(),note.text.toString()); autoBackup(); showFinanceHistory() }
        }.showL()
    }
    private fun showFinanceHistory() {
        val root=base("گردش مالی")
        val rows=store.entries()
        if(rows.isEmpty()) body.addView(label("هنوز عملیات مالی ثبت نشده است."))
        rows.forEach { e -> body.addView(card().apply {
            addView(label("${e.kind} · ${e.accountName}",16f).apply { typeface=Typeface.DEFAULT_BOLD })
            addView(label(money(e.amount),16f).apply { setTextColor(if(e.kind=="درآمد") GREEN else if(e.kind=="هزینه") RED else INK) })
            if(e.category.isNotBlank()) addView(label(e.category,12f).apply { setTextColor(MUTED) })
            if(e.note.isNotBlank()) addView(label(e.note,13f))
            store.attachments(e.id).forEach { a -> addView(btn("پیوست: ${a.second.ifBlank { "فایل رسید" }}") { try { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(a.first),"*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } catch(ex:Exception) { toast("بازکردن فایل ممکن نیست") } }) }
            addView(btn("＋ افزودن رسید یا سند") { pendingAttachmentEntryId=e.id; startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),pickEntryAttachment) })
            addView(label(stamp(e.created),11f).apply { setTextColor(MUTED) })
            val actions=LinearLayout(this@MainActivity).apply { orientation=LinearLayout.HORIZONTAL }
            val isSettlement=e.category=="تسویه اشخاص" || e.category=="تسویه گروهی"
            if(!isSettlement) actions.addView(Button(this@MainActivity).apply { text="ویرایش"; setOnClickListener { editFinanceEntry(e) } },LinearLayout.LayoutParams(0,-2,1f))
            if(!isSettlement || e.dueId!=null) {
                actions.addView(Button(this@MainActivity).apply { text="حذف"; setOnClickListener { AlertDialog.Builder(this@MainActivity).setTitle("حذف عملیات").setMessage(if(isSettlement) "با حذف این تسویه، مانده بدهی/طلب نیز به حالت قبل برمی‌گردد. ادامه می‌دهید؟" else "این عملیات مالی حذف شود؟").setNegativeButton("انصراف",null).setPositiveButton("حذف") { _,_ ->
                    try { store.deleteEntry(e.id); autoBackup(); showFinanceHistory() }
                    catch(ex:Exception) { toast(ex.message ?: "حذف عملیات ناموفق بود") }
                }.showL() } },LinearLayout.LayoutParams(0,-2,1f))
            } else {
                actions.addView(label("تسویه قدیمی یا بدون ارتباط امن؛ حذف آن مجاز نیست.",11f).apply { setTextColor(MUTED) })
            }
            addView(actions)
        }); body.addView(space()) }
        render(root)
    }
    private fun showDues() {
        val root=base("بدهی‌ها و طلب‌ها")
        val totals=store.dueTotals()
        body.addView(hero().apply {
            addView(TextView(this@MainActivity).apply { text="مانده طلب‌ها: ${money(totals.first)}"; textSize=16f; setTextColor(HERO_TEXT) })
            addView(TextView(this@MainActivity).apply { text="مانده بدهی‌ها: ${money(totals.second)}"; textSize=16f; setTextColor(HERO_RED); setPadding(0,6,0,0) })
        })
        body.addView(space()); body.addView(btn("＋ ثبت طلب یا بدهی جدید") { showAddDue() }); body.addView(space())
        val rows=store.dues()
        if(rows.isEmpty()) body.addView(label("هنوز طلب یا بدهی سررسیدداری ثبت نشده است."))
        rows.forEach { d ->
            body.addView(card().apply {
                addView(label("${d.personName} · ${d.direction}",16f).apply { typeface=Typeface.DEFAULT_BOLD })
                addView(label("مبلغ: ${money(d.amount)} · پرداخت‌شده: ${money(d.paid)}",13f))
                addView(label("مانده: ${money(d.remaining)}",15f).apply { setTextColor(if(d.direction=="طلب از شخص") GREEN else RED) })
                addView(label("سررسید: ${dateFromStored(d.dueDate).ifBlank { "تعیین نشده" }}",12f).apply { setTextColor(MUTED) })
                if(d.note.isNotBlank()) addView(label(d.note,12f))
                if(d.remaining>0) addView(btn("ثبت تسویه / دریافت یا پرداخت") { showSettleDue(d) })
                addView(btn("حذف مورد") { AlertDialog.Builder(this@MainActivity).setMessage("این مورد سررسید حذف شود؟ تراکنش‌های تسویه قبلی حذف نمی‌شوند.").setNegativeButton("انصراف",null).setPositiveButton("حذف") { _,_ -> store.deleteDue(d.id); autoBackup(); showDues() }.showL() })
            }); body.addView(space())
        }
        render(root)
    }
    private fun showAddDue() {
        val ps=store.people(); if(ps.isEmpty()) { showAddPerson(); return }
        val root=base("ثبت طلب یا بدهی")
        val person=Spinner(this).apply { adapter=choices(ps.map{it.second}) }
        val direction=Spinner(this).apply { adapter=choices(listOf("طلب از شخص","بدهی به شخص")) }
        val amount=field("مبلغ کل به ${unitFa()}").apply { inputType=android.text.InputType.TYPE_CLASS_NUMBER }
        val date=field(if(isJalali()) "سررسید شمسی؛ مثال ۱۴۰۵/۱۰/۱۵" else "Due date Gregorian; example 2026-12-22").dated()
        val note=field("شرح یا توضیح")
        body.addView(label("شخص")); body.addView(person); body.addView(label("نوع")); body.addView(direction); body.addView(label("مبلغ")); body.addView(amount); body.addView(label("تاریخ سررسید")); body.addView(date); body.addView(label("توضیحات")); body.addView(note)
        body.addView(btn("ذخیره") { val v=amountValue(amount.text.toString()); if(v==null||v<=0) toast("مبلغ معتبر وارد کنید") else if(date.text.isNotBlank()&&dateToStored(date.text.toString()).isBlank()) toast("تاریخ معتبر نیست") else { store.addDue(ps[person.selectedItemPosition].first,direction.selectedItem.toString(),v,dateToStored(date.text.toString().trim()),note.text.toString().trim()); autoBackup(); showDues() } })
        render(root)
    }
    private fun showSettleDue(d:Store.DueRow) {
        val asList=store.accounts(); if(asList.isEmpty()) { showAddAccount(); return }
        val panel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(18,8,18,0) }
        val account=Spinner(this).apply { adapter=choices(asList.map{it.name}) }
        val amount=field("مبلغ این تسویه؛ حداکثر ${money(d.remaining)}").apply { inputType=android.text.InputType.TYPE_CLASS_NUMBER }
        val note=field("توضیحات")
        panel.addView(label("حساب ${if(d.direction=="طلب از شخص") "دریافت" else "پرداخت"}")); panel.addView(account); panel.addView(label("مبلغ")); panel.addView(amount); panel.addView(label("شرح")); panel.addView(note)
        AlertDialog.Builder(this).setTitle("تسویه ${d.personName}").setView(panel).setNegativeButton("انصراف",null).setPositiveButton("ثبت تسویه") { _,_ -> val v=amountValue(amount.text.toString()); if(v==null||v<=0||v>d.remaining) toast("مبلغ تسویه معتبر نیست") else { try { store.settleDue(d.id,asList[account.selectedItemPosition].id,v,note.text.toString()); autoBackup(); showDues() } catch(e:Exception) { toast("ثبت تسویه ناموفق بود: ${e.message}") } } }.showL()
    }
    private fun showReports(fromValue:String="",toValue:String="") {
        val root=base("گزارش‌های مالی")
        val from=field(if(isJalali()) "از تاریخ شمسی YYYY-MM-DD (اختیاری)" else "From date YYYY-MM-DD (optional)").dated().apply { setText(if(fromValue.isBlank()) "" else dateFromStored(fromValue)) }
        val to=field(if(isJalali()) "تا تاریخ شمسی YYYY-MM-DD (اختیاری)" else "To date YYYY-MM-DD (optional)").dated().apply { setText(if(toValue.isBlank()) "" else dateFromStored(toValue)) }
        body.addView(label("بازه گزارش؛ برای گزارش کامل، تاریخ‌ها را خالی بگذارید."))
        body.addView(from); body.addView(space()); body.addView(to); body.addView(space())
        body.addView(btn("اعمال بازه و محاسبه گزارش") {
            val f=dateToStored(from.text.toString().trim()); val t=dateToStored(to.text.toString().trim())
            val iso=Regex("\\d{4}-\\d{2}-\\d{2}")
            if((from.text.isNotBlank()&&f.isBlank())||(to.text.isNotBlank()&&t.isBlank())) toast("تاریخ معتبر نیست")
            else if((f.isNotBlank()&&!f.matches(iso))||(t.isNotBlank()&&!t.matches(iso))) toast("تاریخ را با قالب YYYY-MM-DD وارد کنید")
            else if(f.isNotBlank()&&t.isNotBlank()&&f>t) toast("تاریخ شروع نباید بعد از پایان باشد")
            else showReports(f,t)
        })
        val rows=store.reportEntries(fromValue,toValue)
        val income=rows.filter{it.kind=="درآمد"}.sumOf{it.amount}
        val expense=rows.filter{it.kind=="هزینه"}.sumOf{it.amount}
        body.addView(space())
        body.addView(hero().apply {
            addView(TextView(this@MainActivity).apply { text="خلاصه عملکرد در بازه انتخابی"; textSize=16f; typeface=Typeface.DEFAULT_BOLD; setTextColor(HERO_TEXT) })
            addView(TextView(this@MainActivity).apply { text="درآمد: ${money(income)}"; textSize=14f; setTextColor(HERO_MUTED); setPadding(0,8,0,0) })
            addView(TextView(this@MainActivity).apply { text="هزینه: ${money(expense)}"; textSize=14f; setTextColor(HERO_RED); setPadding(0,5,0,0) })
            addView(TextView(this@MainActivity).apply { text="خالص: ${money(income-expense)}"; textSize=18f; typeface=Typeface.DEFAULT_BOLD; setTextColor(HERO_TEXT); setPadding(0,8,0,0) })
            addView(TextView(this@MainActivity).apply { text="تعداد عملیات: ${nf.format(rows.size)}"; textSize=12f; setTextColor(HERO_MUTED); setPadding(0,5,0,0) })
        })
        body.addView(space()); body.addView(label("تحلیل بر اساس دسته‌بندی",17f).apply { typeface=Typeface.DEFAULT_BOLD })
        val categories=rows.filter{it.kind=="درآمد"||it.kind=="هزینه"}.groupBy{(it.category.ifBlank{"بدون دسته‌بندی"}) to it.kind}
        if(categories.isEmpty()) body.addView(label("در این بازه عملیات درآمد یا هزینه‌ای ثبت نشده است."))
        categories.entries.sortedByDescending{it.value.sumOf{x->x.amount}}.forEach { (key,list) ->
            val cat=key.first; val kind=key.second; val sum=list.sumOf{it.amount}
            body.addView(card().apply { addView(label("$cat · $kind",14f).apply{typeface=Typeface.DEFAULT_BOLD}); addView(label(money(sum),15f).apply{setTextColor(if(kind=="درآمد") GREEN else RED)}) }); body.addView(space())
        }
        body.addView(label("وضعیت فعلی حساب‌ها",17f).apply { typeface=Typeface.DEFAULT_BOLD })
        store.accounts().forEach { a -> body.addView(card().apply { addView(label(a.name,14f)); addView(label(money(a.balance),15f).apply{setTextColor(GREEN)}) }); body.addView(space()) }
        val due=store.dueTotals()
        body.addView(card().apply { addView(label("مانده تعهدات اشخاص",15f).apply{typeface=Typeface.DEFAULT_BOLD}); addView(label("طلب‌های باز: ${money(due.first)}",14f).apply{setTextColor(GREEN)}); addView(label("بدهی‌های باز: ${money(due.second)}",14f).apply{setTextColor(RED)}) })
        body.addView(space()); body.addView(btn("خروجی Excel-compatible CSV") { exportReportCsv(rows,fromValue,toValue) }); body.addView(space())
        body.addView(btn("خروجی PDF گزارش") { exportReportPdf(rows,fromValue,toValue,income,expense) })
        body.addView(space()); body.addView(label("نکته: تاریخ فیلتر بر اساس تاریخ میلادی ذخیره‌شده در پایگاه داده است. مانده حساب‌ها و بدهی/طلب، وضعیت فعلی را نشان می‌دهند؛ نه مانده تاریخی در انتهای بازه.",12f).apply{setTextColor(MUTED)})
        render(root)
    }
    private fun csvCell(value:String):String="\""+value.replace("\"","\"\"")+"\""
    private fun exportReportCsv(rows:List<Store.EntryRow>,from:String,to:String) {
        val sb=StringBuilder("\uFEFFتاریخ,نوع,حساب,مبلغ,دسته‌بندی,توضیحات\r\n")
        rows.forEach { e -> sb.append(listOf(stamp(e.created),e.kind,e.accountName,shown(e.amount).toString(),e.category,e.note).joinToString(","){csvCell(it)}).append("\r\n") }
        pendingReport=sb.toString().toByteArray(Charsets.UTF_8)
        pendingReportName="financial-report.csv"
        val i=Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/csv").putExtra(Intent.EXTRA_TITLE,pendingReportName)
        startActivityForResult(i,4106)
    }
    private fun exportReportPdf(rows:List<Store.EntryRow>,from:String,to:String,income:Long,expense:Long) {
        try {
            val doc=android.graphics.pdf.PdfDocument()
            val paint=android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color=Color.BLACK; textSize=11f }
            val pageWidth=595; val pageHeight=842; val contentWidth=515
            var pageNo=1
            var page=doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(pageWidth,pageHeight,pageNo).create())
            var y=42f
            fun newPage() {
                doc.finishPage(page); pageNo++
                page=doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(pageWidth,pageHeight,pageNo).create())
                y=42f
            }
            fun paragraph(value:String, bold:Boolean=false) {
                paint.typeface=if(bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                val text=value.ifBlank { " " }
                val layout=android.text.StaticLayout.Builder.obtain(text,0,text.length,paint,contentWidth)
                    .setAlignment(android.text.Layout.Alignment.ALIGN_NORMAL)
                    .setTextDirection(android.text.TextDirectionHeuristics.FIRSTSTRONG_RTL)
                    .setIncludePad(false)
                    .build()
                if(y+layout.height>pageHeight-35) newPage()
                page.canvas.save(); page.canvas.translate(40f,y); layout.draw(page.canvas); page.canvas.restore()
                y+=layout.height+9f
            }
            paragraph("NUVORO · گزارش مالی",true)
            paragraph("بازه: ${from.ifBlank { "همه تاریخ‌ها" }} تا ${to.ifBlank { "همه تاریخ‌ها" }}")
            paragraph("درآمد: ${money(income)} | هزینه: ${money(expense)} | خالص: ${money(income-expense)}",true)
            paragraph("────────────────────────────────────────")
            rows.forEach { paragraph("${stamp(it.created)} | ${it.kind} | ${it.accountName} | ${money(it.amount)} | ${it.category} | ${it.note}") }
            if(rows.isEmpty()) paragraph("در بازه انتخاب‌شده تراکنشی ثبت نشده است.")
            doc.finishPage(page)
            val out=java.io.ByteArrayOutputStream(); doc.writeTo(out); doc.close()
            pendingReport=out.toByteArray(); pendingReportName="nuvoro-financial-report.pdf"
            val i=Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf").putExtra(Intent.EXTRA_TITLE,pendingReportName)
            startActivityForResult(i,4106)
        } catch(e:Exception) { toast("ساخت PDF ناموفق بود: ${e.message}") }
    }
    private fun showBudget() {
        val root=base("مدیریت بودجه و پس‌انداز")
        val day=java.text.SimpleDateFormat("yyyy-MM-dd",Locale.US)
        val today=day.format(java.util.Date())
        // In the Jalali calendar these keys are Jalali, e.g. 1405-10.
        val monthKey=dateFromStored(today).take(7)
        val yearKey=monthKey.take(4)
        if(isJalali() && !prefs.getBoolean("budgetsMovedToJalali",false)) {
            listOf(Triple("monthly",today.take(7),monthKey),Triple("yearly",today.take(4),yearKey)).forEach { (type,old,new) ->
                if(store.budgets(type,new).isEmpty()) store.budgets(type,old).forEach { store.saveBudget(type,new,it.category,it.limit) }
            }
            prefs.edit().putBoolean("budgetsMovedToJalali",true).apply(); autoBackup()
        }
        val utc=java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.US).apply { timeZone=java.util.TimeZone.getTimeZone("UTC") }
        val expenses=store.entries().filter { it.kind=="هزینه" }.map { e -> e to runCatching { dateFromStored(day.format(utc.parse(e.created)!!)) }.getOrDefault("") }
        fun budgetsOf(type:String,key:String)=store.budgets(type,key).map { b -> b.copy(spent=expenses.filter { (e,date) -> date.startsWith(key) && (b.category.isBlank()||e.category==b.category) }.sumOf { it.first.amount }) }
        body.addView(label("بودجه ماهانه · $monthKey",17f).apply { typeface=Typeface.DEFAULT_BOLD })
        val monthly=budgetsOf("monthly",monthKey)
        if(monthly.isEmpty()) body.addView(card().apply { addView(label("برای این ماه بودجه‌ای ثبت نشده است.").apply { setTextColor(MUTED) }) })
        monthly.forEach { b ->
            val title=if(b.category.isBlank()) "بودجه کل ماه" else "دسته‌بندی: ${b.category}"
            val remaining=b.limit-b.spent; val pct=((b.spent.toDouble()/b.limit)*100).toInt().coerceAtMost(100)
            body.addView(card().apply {
                addView(label(title,15f).apply { typeface=Typeface.DEFAULT_BOLD })
                addView(label("مصرف: ${money(b.spent)} از ${money(b.limit)}",13f))
                val bar=ProgressBar(this@MainActivity,null,android.R.attr.progressBarStyleHorizontal).apply { max=100; progress=pct; progressTintList=android.content.res.ColorStateList.valueOf(if(b.spent>b.limit) RED else GREEN) }
                addView(bar,LinearLayout.LayoutParams(-1,12))
                addView(label(if(remaining>=0) "مانده بودجه: ${money(remaining)}" else "عبور از سقف: ${money(-remaining)}",13f).apply { setTextColor(if(remaining>=0) GREEN else RED) })
                addView(btn("حذف بودجه") { AlertDialog.Builder(this@MainActivity).setMessage("این بودجه حذف شود؟").setNegativeButton("لغو",null).setPositiveButton("حذف") { _,_->store.deleteBudget(b.id); autoBackup(); showBudget() }.showL() })
            }); body.addView(space())
        }
        body.addView(btn("＋ تعریف بودجه ماهانه") { showAddBudget("monthly",monthKey) }); body.addView(space())
        body.addView(label("بودجه سالانه · $yearKey",17f).apply { typeface=Typeface.DEFAULT_BOLD })
        val yearly=budgetsOf("yearly",yearKey)
        if(yearly.isEmpty()) body.addView(label("برای این سال بودجه‌ای ثبت نشده است.").apply { setTextColor(MUTED) })
        yearly.forEach { b ->
            val remaining=b.limit-b.spent
            body.addView(card().apply { addView(label(if(b.category.isBlank()) "بودجه کل سال" else "${b.category} · بودجه سالانه",15f)); addView(label("مصرف: ${money(b.spent)} از ${money(b.limit)}")); addView(label(if(remaining>=0) "مانده: ${money(remaining)}" else "عبور از سقف: ${money(-remaining)}").apply { setTextColor(if(remaining>=0) GREEN else RED) }); addView(btn("حذف بودجه") { store.deleteBudget(b.id); autoBackup(); showBudget() }) }); body.addView(space())
        }
        body.addView(btn("＋ تعریف بودجه سالانه") { showAddBudget("yearly",yearKey) }); body.addView(space())
        body.addView(label("اهداف پس‌انداز",18f).apply { typeface=Typeface.DEFAULT_BOLD })
        body.addView(btn("＋ هدف جدید پس‌انداز") { showAddGoal() }); body.addView(space())
        val goals=store.goals()
        if(goals.isEmpty()) body.addView(label("هنوز هدف پس‌اندازی تعریف نشده است.").apply { setTextColor(MUTED) })
        goals.forEach { g ->
            val pct=((g.saved.toDouble()/g.target)*100).toInt().coerceAtMost(100)
            body.addView(card().apply {
                addView(label(g.name,16f).apply { typeface=Typeface.DEFAULT_BOLD })
                addView(label("${money(g.saved)} از ${money(g.target)} · ${pct}%"))
                addView(ProgressBar(this@MainActivity,null,android.R.attr.progressBarStyleHorizontal).apply { max=100; progress=pct; progressTintList=android.content.res.ColorStateList.valueOf(GREEN) },LinearLayout.LayoutParams(-1,12))
                if(g.targetDate.isNotBlank()) addView(label("تاریخ هدف: ${g.targetDate}",12f).apply { setTextColor(MUTED) })
                addView(btn("＋ ثبت پس‌انداز") { val input=EditText(this@MainActivity).apply { hint="مبلغ پس‌انداز"; inputType=2 }; AlertDialog.Builder(this@MainActivity).setTitle("افزودن به ${g.name}").setView(input).setNegativeButton("لغو",null).setPositiveButton("ثبت") { _,_-> val n=amountValue(input.text.toString()); if(n==null||n<=0) toast("مبلغ معتبر وارد کنید") else { store.addGoalSaving(g.id,n); autoBackup(); showBudget() } }.showL() })
                addView(btn("حذف هدف") { AlertDialog.Builder(this@MainActivity).setMessage("این هدف حذف شود؟").setNegativeButton("لغو",null).setPositiveButton("حذف") { _,_->store.deleteGoal(g.id); autoBackup(); showBudget() }.showL() })
            }); body.addView(space())
        }
        render(root)
    }
    private fun showAddBudget(type:String,key:String) {
        val panel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(20,8,20,0) }
        val category=EditText(this).apply { hint="دسته‌بندی (خالی = بودجه کل)" }
        val amount=EditText(this).apply { hint="سقف بودجه به ${unitFa()}"; inputType=2 }
        panel.addView(category); panel.addView(amount)
        AlertDialog.Builder(this).setTitle(if(type=="monthly") "بودجه ماهانه" else "بودجه سالانه").setView(panel).setNegativeButton("لغو",null).setPositiveButton("ذخیره") { _,_-> val n=amountValue(amount.text.toString()); if(n==null||n<=0) toast("مبلغ معتبر وارد کنید") else { store.saveBudget(type,key,category.text.toString().trim(),n); autoBackup(); showBudget() } }.showL()
    }
    private fun showAddGoal() {
        val panel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(20,8,20,0) }
        val name=EditText(this).apply { hint="نام هدف" }
        val target=EditText(this).apply { hint="مبلغ هدف به ${unitFa()}"; inputType=2 }
        val date=EditText(this).apply { hint="تاریخ هدف (اختیاری)" }.dated()
        panel.addView(name); panel.addView(target); panel.addView(date)
        AlertDialog.Builder(this).setTitle("هدف پس‌انداز جدید").setView(panel).setNegativeButton("لغو",null).setPositiveButton("ذخیره") { _,_-> val n=amountValue(target.text.toString()); if(name.text.isBlank()||n==null||n<=0) toast("نام و مبلغ معتبر وارد کنید") else { store.addGoal(name.text.toString().trim(),n,date.text.toString().trim()); autoBackup(); showBudget() } }.showL()
    }
    private fun showRecurring() {
        val root=base("پرداخت‌های تکرارشونده")
        body.addView(label("پرداخت‌های برنامه‌ریزی‌شده",17f).apply { typeface=Typeface.DEFAULT_BOLD })
        body.addView(label("پرداخت تکرارشونده با تأیید شما ثبت می‌شود؛ برنامه به‌صورت خودکار از حسابتان پول کم نمی‌کند.",12f).apply { setTextColor(MUTED) })
        body.addView(space())
        body.addView(btn("＋ تعریف پرداخت تکرارشونده") { showAddRecurring() }); body.addView(space())
        val rows=store.recurringPayments()
        if(rows.isEmpty()) body.addView(label("هنوز پرداخت تکرارشونده‌ای تعریف نشده است."))
        rows.forEach { r ->
            body.addView(card().apply {
                addView(label(r.title,16f).apply { typeface=Typeface.DEFAULT_BOLD })
                addView(label("${r.kind} · ${money(r.amount)} · ${r.accountName}"))
                addView(label("دسته: ${r.category.ifBlank { "عمومی" }} · هر ${r.intervalMonths} ماه",12f).apply { setTextColor(MUTED) })
                addView(label("سررسید بعدی: ${dateFromStored(r.nextDate)}",13f))
                if(r.note.isNotBlank()) addView(label(r.note,12f))
                if(r.active) addView(btn("ثبت این نوبت و انتقال به سررسید بعدی") { AlertDialog.Builder(this@MainActivity).setMessage("${r.title} به مبلغ ${money(r.amount)} در گردش مالی ثبت شود؟").setNegativeButton("انصراف",null).setPositiveButton("ثبت") { _,_ -> try { store.processRecurring(r.id); autoBackup(); showRecurring() } catch(e:Exception) { toast("ثبت ناموفق بود: ${e.message}") } }.showL() })
                addView(btn("حذف برنامه") { AlertDialog.Builder(this@MainActivity).setMessage("برنامه تکرارشونده حذف شود؟ تراکنش‌های ثبت‌شده قبلی باقی می‌مانند.").setNegativeButton("انصراف",null).setPositiveButton("حذف") { _,_ -> store.deleteRecurring(r.id); autoBackup(); showRecurring() }.showL() })
            }); body.addView(space())
        }
        body.addView(label("یادآوری سررسیدها",17f).apply { typeface=Typeface.DEFAULT_BOLD }); body.addView(space())
        val dueRows=store.dues().filter { it.remaining>0 && it.dueDate.isNotBlank() }.sortedBy{it.dueDate}
        if(dueRows.isEmpty()) body.addView(label("مورد سررسیددارِ باز وجود ندارد."))
        dueRows.forEach { d -> body.addView(card().apply { addView(label("${d.personName} · ${d.direction}",14f)); addView(label("${dateFromStored(d.dueDate)} · مانده ${money(d.remaining)}",13f).apply{setTextColor(if(d.direction=="طلب از شخص") GREEN else RED)}) }); body.addView(space()) }
        render(root)
    }
    private fun showAddRecurring() {
        val accounts=store.accounts(); if(accounts.isEmpty()) { showAddAccount(); return }
        val panel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(18,8,18,0) }
        val title=field("عنوان؛ مثال اجاره خانه")
        val account=Spinner(this).apply { adapter=choices(accounts.map{it.name}) }
        val kind=Spinner(this).apply { adapter=choices(listOf("هزینه","درآمد")) }
        val amount=field("مبلغ به ${unitFa()}").apply{inputType=android.text.InputType.TYPE_CLASS_NUMBER}
        val category=field("دسته‌بندی")
        val interval=Spinner(this).apply { adapter=choices(listOf("هر ماه","هر ۲ ماه","هر ۳ ماه","هر ۶ ماه","هر ۱۲ ماه")) }
        val date=field(if(isJalali()) "سررسید بعدی شمسی؛ مثال ۱۴۰۵/۱۰/۱۵" else "Next due date; YYYY-MM-DD").dated()
        val note=field("توضیحات اختیاری")
        panel.addView(title); panel.addView(label("حساب")); panel.addView(account); panel.addView(label("نوع")); panel.addView(kind); panel.addView(amount); panel.addView(category); panel.addView(label("تکرار")); panel.addView(interval); panel.addView(date); panel.addView(note)
        AlertDialog.Builder(this).setTitle("پرداخت تکرارشونده جدید").setView(panel).setNegativeButton("لغو",null).setPositiveButton("ذخیره") { _,_ ->
            val n=amountValue(amount.text.toString()); val d=dateToStored(date.text.toString().trim()); val months=listOf(1,2,3,6,12)[interval.selectedItemPosition]
            if(title.text.isBlank()||n==null||n<=0||!d.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) toast("عنوان، مبلغ و تاریخ معتبر وارد کنید") else { try { store.addRecurring(title.text.toString().trim(),accounts[account.selectedItemPosition].id,n,kind.selectedItem.toString(),category.text.toString().trim(),months,d,note.text.toString().trim()); autoBackup(); showRecurring() } catch(e:Exception) { toast("ذخیره ناموفق بود: ${e.message}") } }
        }.showL()
    }
    private fun showCategories() {
        val root=base("دسته‌بندی‌های مالی")
        body.addView(btn("＋ افزودن دسته‌بندی") { val f=field("نام دسته‌بندی"); AlertDialog.Builder(this).setTitle("دسته‌بندی جدید").setView(f).setNegativeButton("لغو",null).setPositiveButton("ذخیره"){_,_->try{store.saveCategory(f.text.toString());autoBackup();showCategories()}catch(e:Exception){toast("نامعتبر است")}}.showL() }); body.addView(space())
        store.categories().forEach { name -> body.addView(card().apply { addView(label(name,16f)); addView(btn("حذف دسته‌بندی") { AlertDialog.Builder(this@MainActivity).setMessage("دسته حذف شود؟ سوابق مالی قبلی تغییر نمی‌کنند.").setNegativeButton("لغو",null).setPositiveButton("حذف"){_,_->store.deleteCategory(name);autoBackup();showCategories()}.showL() }) }); body.addView(space()) }
        render(root)
    }
    private fun showChecks() {
        val root=base("مدیریت چک‌ها")
        body.addView(btn("＋ ثبت چک") { val panel=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(16,8,16,0)}; val no=field("شماره چک"); val direction=Spinner(this).apply{adapter=choices(listOf("دریافتی","پرداختی"))}; val person=field("طرف حساب"); val bank=field("بانک"); val amount=field("مبلغ").apply{inputType=2}; val dateHint=if(isJalali()) "تاریخ شمسی YYYY/MM/DD" else "تاریخ میلادی YYYY-MM-DD"; val issue=field("تاریخ صدور · $dateHint").dated(); val due=field("سررسید · $dateHint").dated(); val note=field("توضیحات"); listOf(no,person,bank,amount,issue,due,note).forEach{panel.addView(it)}; panel.addView(direction); AlertDialog.Builder(this).setTitle("چک جدید").setView(panel).setNegativeButton("لغو",null).setPositiveButton("ذخیره"){_,_->val n=amountValue(amount.text.toString());if(n==null||n<=0)toast("مبلغ معتبر وارد کنید")else{store.addCheck(no.text.toString(),direction.selectedItem.toString(),person.text.toString(),bank.text.toString(),n,dateToStored(issue.text.toString()),dateToStored(due.text.toString()),note.text.toString());autoBackup();showChecks()}}.showL() }); body.addView(space())
        store.checks().forEach { c -> body.addView(card().apply { addView(label("${c.direction} · ${c.number.ifBlank{"بدون شماره"}}",16f)); addView(label("${c.person} · ${money(c.amount)}")); addView(label("بانک: ${c.bank} · سررسید: ${dateFromStored(c.dueDate)}")); addView(label("وضعیت: ${c.status}")); addView(btn("تغییر وضعیت") { val states=listOf("در انتظار","وصول شد","پرداخت شد","برگشت خورد","باطل شد"); AlertDialog.Builder(this@MainActivity).setTitle("وضعیت چک").setItems(states.toTypedArray()){_,i->store.updateCheckStatus(c.id,states[i]);autoBackup();showChecks()}.showL() }); addView(btn("حذف چک") { AlertDialog.Builder(this@MainActivity).setMessage("چک حذف شود؟").setNegativeButton("لغو",null).setPositiveButton("حذف"){_,_->store.deleteCheck(c.id);autoBackup();showChecks()}.showL() }) }); body.addView(space()) }
        render(root)
    }
    private fun showAdvancedSearch() {
        val root=base("جست‌وجوی پیشرفته گردش مالی"); val q=field("جست‌وجو در توضیحات، دسته و حساب"); val kind=Spinner(this).apply{adapter=choices(listOf("همه","درآمد","هزینه","انتقال"))}; val category=Spinner(this).apply{adapter=choices(listOf("همه")+store.categories())}; val from=field("از تاریخ YYYY-MM-DD").dated(); val to=field("تا تاریخ YYYY-MM-DD").dated(); body.addView(q);body.addView(kind);body.addView(category);body.addView(from);body.addView(to); val results=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}; body.addView(results); body.addView(btn("جست‌وجو") { results.removeAllViews(); val rows=store.searchEntries(q.text.toString(),kind.selectedItem.toString(),if(category.selectedItemPosition==0) "همه" else category.selectedItem.toString(),dateToStored(from.text.toString()),dateToStored(to.text.toString())); results.addView(label("${rows.size} نتیجه")); rows.forEach{e->results.addView(card().apply{addView(label("${e.kind} · ${money(e.amount)}",15f));addView(label("${e.category} · ${e.accountName}"));addView(label(e.note));addView(label(stamp(e.created),11f))});results.addView(space())} }); render(root)
    }
    private fun showBulkOperations() {
        val root=base("عملیات گروهی"); val accounts=store.accounts(); if(accounts.size<2){body.addView(label("برای انتقال گروهی حداقل دو حساب لازم است."));render(root);return}; val from=Spinner(this).apply{adapter=choices(accounts.map{it.name})}; val to=Spinner(this).apply{adapter=choices(accounts.map{it.name})}; val amount=field("مبلغ هر انتقال").apply{inputType=2}; val count=field("تعداد انتقال (حداکثر ۱۰۰)").apply{inputType=2}; val note=field("توضیحات"); body.addView(label("انتقال گروهی"));body.addView(from);body.addView(to);body.addView(amount);body.addView(count);body.addView(note);body.addView(btn("ثبت انتقال‌های گروهی") { val n=amountValue(amount.text.toString());val c=integerValue(count.text.toString());if(n==null||c==null||c !in 1..100||from.selectedItemPosition==to.selectedItemPosition)toast("مقادیر انتقال معتبر نیست")else{try{store.addEntriesBulk(accounts[from.selectedItemPosition].id,accounts[to.selectedItemPosition].id,n,"انتقال گروهی",note.text.toString(),c);autoBackup();toast("انتقال‌های گروهی ثبت شد");showBulkOperations()}catch(e:Exception){toast("خطا: ${e.message}")}} }); render(root)
    }
    private fun showBulkDueSettlement() {
        val dueRows=store.dues().filter{it.remaining>0}; val accounts=store.accounts()
        if(dueRows.isEmpty()){toast("تعهد باز برای تسویه وجود ندارد");return}; if(accounts.isEmpty()){toast("ابتدا یک حساب ایجاد کنید");return}
        val selected=BooleanArray(dueRows.size)
        AlertDialog.Builder(this).setTitle("انتخاب بدهی‌ها و طلب‌ها").setMultiChoiceItems(dueRows.map{"${it.personName} · ${it.direction} · مانده ${money(it.remaining)}"}.toTypedArray(),selected){_,which,checked->selected[which]=checked}.setNegativeButton("لغو",null).setPositiveButton("ادامه"){_,_->
            val ids=dueRows.indices.filter{selected[it]}.map{dueRows[it].id}; if(ids.isEmpty()){toast("حداقل یک مورد انتخاب کنید");return@setPositiveButton}
            val panel=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(18,8,18,0)}; val account=Spinner(this).apply{adapter=choices(accounts.map{it.name})}; val amount=field("مبلغ تسویه برای هر مورد").apply{inputType=2}; val note=field("توضیحات");panel.addView(label("حساب مقصد/مبدأ"));panel.addView(account);panel.addView(amount);panel.addView(note)
            AlertDialog.Builder(this).setTitle("تسویه گروهی (${ids.size} مورد)").setView(panel).setNegativeButton("لغو",null).setPositiveButton("ثبت تسویه"){_,_->val n=amountValue(amount.text.toString());if(n==null||n<=0)toast("مبلغ معتبر وارد کنید")else try{store.settleDuesBulk(ids,accounts[account.selectedItemPosition].id,n,note.text.toString());autoBackup();toast("تسویه گروهی ثبت شد");showDues()}catch(e:Exception){toast("هیچ موردی ثبت نشد: ${e.message}")}}.showL()
        }.showL()
    }
    private fun showMore() {
        val root=base("امکانات بیشتر")
        body.addView(label("همه امکانات NUVORO",19f).apply { typeface=Typeface.DEFAULT_BOLD })
        body.addView(label("برای دسترسی سریع، هر بخش را انتخاب کنید.",12f).apply { setTextColor(MUTED) })
        body.addView(space())
        addTileGrid(listOf(Triple("🎯","بودجه و اهداف") { showBudget() },Triple("📊","تحلیل مالی") { showReports() },Triple("🔎","جست‌وجوی پیشرفته") { showAdvancedSearch() },Triple("🏷️","دسته‌بندی‌ها") { showCategories() },Triple("☁️","پشتیبان‌گیری") { showBackup() },Triple("🔒","رمز و اثر انگشت") { showSecurity() },Triple("👤","حساب کاربری") { showProfile() },Triple("🎓","آموزش") { showHelp() },Triple("💬","انتقادات و پیشنهادات") { showFeedback() },Triple("⚙️","تنظیمات") { showSettings() }))
        render(root)
    }
    private fun showHome() {
        val root=base("خانه")
        val style=prefs.getInt("ui_style",0)
        val density=resources.displayMetrics.density
        fun dp(v:Int)=(v*density).toInt()
        val utc=java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.US).apply { timeZone=java.util.TimeZone.getTimeZone("UTC") }
        val day=java.text.SimpleDateFormat("yyyy-MM-dd",Locale.US)
        fun month(x:java.util.Date)=dateFromStored(day.format(x)).take(7)
        val now=month(java.util.Date()); val all=store.entries()
        val current=all.filter { e -> runCatching { month(utc.parse(e.created)!!)==now }.getOrDefault(false) }
        val number=NumberFormat.getNumberInstance(if(isEnglish()) Locale.US else Locale("fa","IR"))
        fun sum(kind:String)=number.format(shown(current.filter{it.kind==kind}.sumOf{it.amount}))
        fun tv(t:String,size:Float,color:Int=INK,bold:Boolean=false)=TextView(this).apply { text=t; setPadding(0,dp(2),0,dp(2)); setTextColor(color); if(bold) typeface=Typeface.DEFAULT_BOLD; textSize=size }
        fun gap(h:Int) { body.addView(View(this),LinearLayout.LayoutParams(1,dp(h))) }
        fun icon(kind:String,cat:String)=when {
            kind=="انتقال"->"⇄"; cat=="خرید"->"🛒"; cat=="حمل\u200Cونقل"->"🚕"; cat=="حقوق"||kind=="درآمد"->"💰"
            cat=="خوراک"->"🍽️"; cat=="مسکن"->"🏠"; cat=="درمان"->"💊"; cat=="قبض و خدمات"->"🧾"; else->"💸"
        }
        body.addView(hero().apply {
            setPadding(dp(4),dp(16),dp(18),dp(16)); setOnClickListener { showAccounts() }
            addView(tv(tr("موجودی کل","Total balance"),13f,HERO_MUTED))
            addView(tv(money(store.accountTotal()),28f,HERO_TEXT,true))
            addView(LinearLayout(this@MainActivity).apply {
                setPadding(0,dp(8),0,0)
                addView(tv(tr("▲ درآمد این ماه","▲ Income this month")+"\n"+sum("درآمد"),12f,HERO_MUTED),LinearLayout.LayoutParams(0,-2,1f))
                addView(tv(tr("▼ هزینه این ماه","▼ Spent this month")+"\n"+sum("هزینه"),12f,HERO_MUTED).apply { gravity=Gravity.END },LinearLayout.LayoutParams(0,-2,1f))
            })
        })
        if(style==0) body.addView(View(this).apply { setBackgroundColor(GREEN) },LinearLayout.LayoutParams(-1,dp(2)))
        val waitingSms=SmsReceiver.pending(this).length()
        lastHomeSmsCount=waitingSms
        if(waitingSms>0) {
            gap(10)
            body.addView(card().apply {
                addView(tv("💬  ${tr("پیامک بانکی منتظر بررسی","Bank SMS waiting for review")}",14f,INK,true))
                addView(tv(tr("تعداد پیامک‌های در انتظار: ","Pending messages: ")+waitingSms,12f,MUTED))
                addView(btn(tr("بررسی پیامک‌ها","Review messages")) { showSmsInbox() })
            })
        }
        gap(14)
        body.addView(LinearLayout(this).apply {
            val items=listOf<Triple<String,String,()->Unit>>(
                Triple("💳",tr("کارت‌ها","Cards"),{ showBankCards() }),Triple("👥",tr("اشخاص","People"),{ showPeople() }),
                Triple("⇄",tr("انتقال","Transfer"),{ showFinanceEntry(kind="انتقال") }),Triple("📊",tr("گزارش","Report"),{ showReports() }))
            items.forEachIndexed { i,t ->
                addView(LinearLayout(this@MainActivity).apply {
                    orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER_HORIZONTAL; setPadding(0,dp(8),0,dp(8)); setOnClickListener { t.third() }
                    if(style!=1) background=rounded(if(style==0) PALE else SURFACE,14f)
                                        addView(tv(t.second,12f).apply { gravity=Gravity.CENTER })
                },LinearLayout.LayoutParams(0,-2,1f).apply { setMargins(dp(4),0,dp(4),0) })
            }
        })
        gap(18)
        body.addView(LinearLayout(this).apply {
            addView(tv("آخرین تراکنش‌ها",16f,INK,true),LinearLayout.LayoutParams(0,-2,1f))
            addView(tv(tr("همه ›","All ›"),13f,GREEN).apply { setOnClickListener { showFinanceHistory() } })
        })
        gap(6)
        if(all.isEmpty()) body.addView(btn("＋ ثبت اولین تراکنش") { showFinanceEntry() })
        else body.addView(card().apply {
            all.take(3).forEachIndexed { i,e ->
                if(i>0) addView(View(this@MainActivity).apply { setBackgroundColor(LINE) },LinearLayout.LayoutParams(-1,dp(1)))
                addView(LinearLayout(this@MainActivity).apply {
                    gravity=Gravity.CENTER_VERTICAL; minimumHeight=dp(58); setOnClickListener { showFinanceHistory() }
                                        addView(LinearLayout(this@MainActivity).apply {
                        orientation=LinearLayout.VERTICAL; setPadding(dp(12),0,dp(12),0)
                        addView(tv(e.category.ifBlank{e.kind},14f)); addView(tv(e.accountName,11f,MUTED))
                    },LinearLayout.LayoutParams(0,-2,1f))
                    val sign=when(e.kind) { "درآمد"->"+"; "هزینه"->"-"; else->"" }
                    addView(tv("\u200E"+sign+number.format(shown(e.amount)),14f,when(e.kind) { "درآمد"->if(style==2) 0xFF35D9BC.toInt() else 0xFF0B7A53.toInt(); "هزینه"->if(style==2) 0xFFFF8A93.toInt() else 0xFFB42318.toInt(); else->INK },true))
                })
            }
        })
        val dues=store.dues().filter { it.remaining>0 && it.dueDate.isNotBlank() }.sortedBy { it.dueDate }.take(3)
        if(dues.isNotEmpty()) { gap(18); body.addView(label("سررسیدهای نزدیک",16f)) }
        dues.forEach { due ->
            body.addView(card().apply {
                setOnClickListener { showDues() }
                addView(tv(due.personName,14f)); addView(tv(money(due.remaining),15f,INK,true)); addView(tv(dateFromStored(due.dueDate),11f,MUTED))
            }); gap(8)
        }
        val spent=current.filter{it.kind=="هزینه"}.groupBy{it.category.ifBlank{"سایر"}}.map{(k,v)->k to v.sumOf{it.amount}}.sortedByDescending{it.second}
        if(spent.isNotEmpty()) {
            val top=if(spent.size>5) spent.take(4)+("سایر دسته‌ها" to spent.drop(4).sumOf{it.second}) else spent
            val colors=listOf(GREEN,RED,0xFF5B7CFA.toInt(),0xFFF2A93B.toInt(),0xFF9B72CF.toInt())
            val total=top.sumOf{it.second}
            gap(18); body.addView(label("هزینه‌های این ماه",16f))
            body.addView(card().apply {
                addView(DonutView(this@MainActivity,top.map{it.second},colors),LinearLayout.LayoutParams(-1,dp(150)))
                top.forEachIndexed { i,(name,amount) -> addView(tv("● $name · ${amount*100/total}%",13f,colors[i])); addView(tv(money(amount),12f,MUTED)) }
            })
        }
        render(root)
    }
    private fun showPlanning() {
        val root=base("تعهدات")
        addTileGrid(listOf(Triple("🤝","بدهی و طلب") { showDues() },Triple("🧾","چک‌ها") { showChecks() },Triple("⏳","وام و اقساط") { showInstallments() },Triple("🔁","پرداخت تکرارشونده") { showRecurring() },Triple("👥","اشخاص") { showPeople() },Triple("📚","گردش حساب اشخاص") { showHistory() },Triple("✓","تسویه گروهی") { showBulkDueSettlement() }))
        val on=ReminderReceiver.enabled(this)
        body.addView(btn(if(on) "خاموش کردن یادآور" else "روشن کردن یادآور روزانه") {
            ReminderReceiver.setEnabled(this,!on)
            if(!on && android.os.Build.VERSION.SDK_INT>=33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"),71)
            showPlanning()
        })
        render(root)
    }
    private fun showInstallments() {
        val people=store.people(); if(people.isEmpty()) { toast("اول وام‌دهنده را به‌عنوان شخص ثبت کنید"); showAddPerson(); return }
        val root=base("وام و اقساط")
        val person=Spinner(this).apply { adapter=choices(people.map{it.second}) }
        val direction=Spinner(this).apply { adapter=choices(listOf("بدهی به شخص","طلب از شخص")) }
        val title=field("عنوان وام")
        val amount=field("مبلغ هر قسط به ${unitFa()}").apply { inputType=android.text.InputType.TYPE_CLASS_NUMBER }
        val count=field("تعداد اقساط").apply { inputType=android.text.InputType.TYPE_CLASS_NUMBER }
        val first=field(if(isJalali()) "تاریخ قسط اول؛ مثال ۱۴۰۵/۱۰/۱۵" else "تاریخ قسط اول؛ مثال 2027-01-15").dated()
        body.addView(label("وام‌دهنده یا وام‌گیرنده")); body.addView(person); body.addView(direction)
        body.addView(title); body.addView(amount); body.addView(count); body.addView(first)
        body.addView(btn("ساخت اقساط") {
            val value=amountValue(amount.text.toString())
            val n=numberValue(count.text.toString())?.toInt() ?: 0
            val dates=monthlyDates(first.text.toString(),n)
            if(value==null||value<=0) toast("مبلغ معتبر وارد کنید")
            else if(n !in 1..360) toast("تعداد اقساط باید بین ۱ تا ۳۶۰ باشد")
            else if(dates.size!=n) toast("تاریخ معتبر نیست")
            else {
                val db=store.writableDatabase; db.beginTransaction()
                try {
                    dates.forEachIndexed { i,d -> store.addDue(people[person.selectedItemPosition].first,direction.selectedItem.toString(),value,d,"${title.text.toString().trim()} — قسط ${i+1} از $n") }
                    db.setTransactionSuccessful()
                } finally { db.endTransaction() }
                autoBackup(); toast("اقساط ثبت شد"); showDues()
            }
        })
        render(root)
    }
    // Same day every month in the selected calendar; shorter months use their last day.
    private fun monthlyDates(first:String,n:Int):List<String> {
        if(n !in 1..360) return emptyList()
        val start=dateToStored(first).replace('/','-')
        if(!Regex("\\d{4}-\\d{1,2}-\\d{1,2}").matches(start)) return emptyList()
        val p=runCatching { dateFromStored(start).split("-","/").map{it.toInt()} }.getOrNull() ?: return emptyList()
        if(p.size!=3 || p[1] !in 1..12 || p[2] !in 1..31) return emptyList()
        return (0 until n).mapNotNull { i ->
            val m=p[1]-1+i; val year=p[0]+m/12; val month=m%12+1
            if(isJalali()) (p[2] downTo 1).asSequence().map { dateToStored("$year/$month/$it") }.firstOrNull { it.isNotBlank() }
            else {
                val c=java.util.GregorianCalendar(year,month-1,1)
                "%04d-%02d-%02d".format(Locale.US,year,month,minOf(p[2],c.getActualMaximum(java.util.Calendar.DAY_OF_MONTH)))
            }
        }
    }


    // negative balance: the person owes me (+); positive: I owe them (-)
    private fun balanceText(bal:Long)=if(bal==0L) tr("تسویه‌شده","Settled") else if(bal<0) "\u200E+ "+money(-bal)+"  "+tr("طلب من","owed to me") else "\u200E− "+money(bal)+"  "+tr("بدهی من","I owe")
    private fun balanceColor(bal:Long)=if(bal==0L) MUTED else if(bal<0) 0xFF159E7A.toInt() else RED
    // Per-row direction for the ledger list: "بدهکاری" records that the other person owes me more (favorable, +, green);
    // "بستانکاری" records that I owe them more (unfavorable, −, red). Settlement rows keep a neutral label/color.
    private fun txRowColor(kind:String)=when(kind) { "بدهکاری"->0xFF159E7A.toInt(); "بستانکاری"->RED; else->MUTED }
    private fun txRowLabel(kind:String)=when(kind) { "بدهکاری"->tr("+ طلب من","+ owed to me"); "بستانکاری"->tr("− بدهی من","− I owe"); else->kind }
    private fun showPeople() {
        val root=base("اشخاص و طرف‌حساب‌ها")
        body.addView(btn("＋ افزودن شخص") { showAddPerson() })
        val ps=store.people()
        if(ps.isEmpty()) body.addView(label("هنوز شخصی ثبت نشده است."))
        val search=field(tr("جست‌وجوی نام یا شماره","Search name or phone")); if(ps.isNotEmpty()) { body.addView(search); body.addView(space()) }
        val rows=mutableListOf<Pair<String,List<View>>>()
        var net=0L
        ps.forEach { p ->
            val card=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(12,8,12,8); setOnClickListener { showHistory(p.first) } }
            val identity=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
            val avatar=ImageView(this).apply {
                val size=(42*resources.displayMetrics.density).toInt()
                layoutParams=LinearLayout.LayoutParams(size,size).apply { marginEnd=12 }
                scaleType=ImageView.ScaleType.CENTER_CROP
                background=rounded(PALE,28f)
                val photo=store.personPhoto(p.first)
                if(!photo.isNullOrBlank()) try { setImageURI(Uri.parse(photo)) } catch (_:Exception) {}
                if(drawable==null) setImageDrawable(android.graphics.drawable.ColorDrawable(PALE))
            }
            identity.addView(avatar)
            val identityText=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; addView(label(p.second,17f)); if(p.third.isNotBlank()) addView(label("\u2066${p.third}\u2069",13f)) }
            identity.addView(identityText,LinearLayout.LayoutParams(0,-2,1f)); card.addView(identity)
            val bal=store.balance(p.first); net+=bal
            identityText.addView(label(balanceText(bal),14f).apply { setTextColor(balanceColor(bal)); typeface=Typeface.DEFAULT_BOLD })
            identity.addView(label(tr("＋ تراکنش","＋ Entry"),13f).apply { setTextColor(GREEN); typeface=Typeface.DEFAULT_BOLD; setPadding(20,28,20,28); setOnClickListener { showTransaction(p.first) } })
            card.addView(View(this).apply { setBackgroundColor(LINE) },LinearLayout.LayoutParams(-1,2))
            val gap=space(); body.addView(card); body.addView(gap); rows.add(p.second+" "+p.third to listOf(card,gap))
        }
        search.onText { query -> rows.forEach { (key,views) -> val show=if(key.contains(query.trim(),true)) View.VISIBLE else View.GONE; views.forEach { it.visibility=show } } }
        val (received,paid)=store.cashTotals()
        val bar=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; setPadding(28,16,28,16); background=rounded(PALE,0f)
            val balances=ps.map { store.balance(it.first) }
            val owedToMe=balances.filter { it<0 }.sumOf { -it }; val iOwe=balances.filter { it>0 }.sumOf { it }
            if(owedToMe+iOwe>0) {
                addView(LinearLayout(this@MainActivity).apply {
                    listOf(owedToMe to 0xFF0B7A53.toInt(),iOwe to 0xFFB42318.toInt()).forEach { (v,c) -> if(v>0) addView(View(this@MainActivity).apply { background=rounded(c,8f) },LinearLayout.LayoutParams(0,16,v.toFloat()).apply { setMargins(3,0,3,8) }) }
                })
                addView(label(tr("طلب من: ","Owed to me: ")+money(owedToMe),13f).apply { setTextColor(0xFF0B7A53.toInt()) })
                addView(label(tr("بدهی من: ","I owe: ")+money(iOwe),13f).apply { setTextColor(0xFFB42318.toInt()) })
            }
            addView(label(tr("جمع دریافتی: ","Total received: ")+money(received),13f))
            addView(label(tr("جمع پرداختی: ","Total paid: ")+money(paid),13f))
            addView(label(tr("وضعیت کل: ","Overall: ")+balanceText(net),15f).apply { setTextColor(balanceColor(net)); typeface=Typeface.DEFAULT_BOLD })
        }
        root.addView(bar,root.childCount-1)
        render(root)
    }
    private fun space()=View(this).apply { layoutParams=LinearLayout.LayoutParams(1,12) }
    private fun showAddPerson() {
        val root=base("افزودن شخص")
        val name=field("نام و نام خانوادگی"); val phone=field("شماره تماس (اختیاری)")
        personNameField=name; personPhoneField=phone; pendingPersonPhoto=null
        body.addView(label("اطلاعات شخص"))
        body.addView(name); body.addView(phone)
        body.addView(space())
        body.addView(btn("انتخاب از دفتر تلفن گوشی") {
            try { startActivityForResult(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), pickContact) }
            catch (_:Exception) { toast("برنامه مخاطبین در دسترس نیست") }
        })
        body.addView(space())
        body.addView(btn("انتخاب عکس از گالری") {
            val i=Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
            startActivityForResult(i,pickPersonPhoto)
        })
        body.addView(label("عکس اختیاری است؛ می‌توانی بعداً هم آن را تغییر دهی.",12f).apply { setTextColor(MUTED) })
        body.addView(space())
        body.addView(btn("ذخیره شخص") {
            val n=name.text.toString().trim()
            if(n.isEmpty()) toast("نام را وارد کنید")
            else { store.addPerson(n,phone.text.toString().trim(),pendingPersonPhoto?.toString()); autoBackup(); personNameField=null; personPhoneField=null; pendingPersonPhoto=null; showPeople() }
        })
        render(root)
    }
    private fun showTransaction(preselect:Long?=null) {
        val root=base("ثبت تراکنش")
        val ps=store.people()
        if(ps.isEmpty()) { body.addView(label("ابتدا یک شخص اضافه کنید.")); body.addView(btn("افزودن شخص") { showAddPerson() }); render(root); return }
        val names=ps.map{it.second}; val spinner=Spinner(this)
        spinner.adapter=choices(names)
        if(preselect!=null) spinner.setSelection(ps.indexOfFirst{it.first==preselect}.coerceAtLeast(0))
        val kind=Spinner(this); kind.adapter=choices(listOf("بدهکاری","بستانکاری"))
        val amount=field("مبلغ به ${unitFa()}").apply { inputType=android.text.InputType.TYPE_CLASS_NUMBER }
        val note=field("شرح تراکنش (اختیاری)")
        body.addView(label("طرف حساب")); body.addView(spinner); body.addView(label("نوع تراکنش")); body.addView(kind); body.addView(label("مبلغ")); body.addView(amount); body.addView(label("توضیحات")); body.addView(note)
        val txDate=todayField(); body.addView(label("تاریخ")); body.addView(txDate)
        body.addView(btn("ثبت تراکنش") { val n=amountValue(amount.text.toString()); if(n==null||n<=0) toast("مبلغ معتبر وارد کنید") else { store.addTx(ps[spinner.selectedItemPosition].first,n,kind.selectedItem.toString(),note.text.toString()); setRecordDate("tx",txDate); autoBackup(); toast("تراکنش ثبت شد"); showPeople() } })
        render(root)
    }
    private fun requestBackupPassword(restore:Boolean) {
        val input=EditText(this).apply { hint="رمز پشتیبان (حداقل ۸ کاراکتر)"; inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD }
        AlertDialog.Builder(this).setTitle(if(restore) "رمز فایل پشتیبان" else "تعیین رمز پشتیبان").setView(input)
            .setPositiveButton("ادامه") { _,_ ->
                val pass=input.text.toString()
                if(pass.length<8) { toast("رمز باید حداقل ۸ کاراکتر باشد"); return@setPositiveButton }
                pendingBackupPassword=pass
                val intent=if(restore) Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json") else Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE,"daftar-hesab-encrypted-backup.json")
                startActivityForResult(intent,if(restore) openBackup else createBackup)
            }.setNegativeButton("انصراف",null).showL()
    }
    private fun backupKey(password:String,salt:ByteArray):SecretKeySpec {
        val spec=PBEKeySpec(password.toCharArray(),salt,200000,256)
        return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded,"AES")
    }
    private fun encryptBackup(plain:String,password:String):String {
        val salt=ByteArray(16).also{SecureRandom().nextBytes(it)}
        val cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE,backupKey(password,salt))
        val encrypted=cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return JSONObject().put("format","daftar-hesab-encrypted-v1").put("salt",Base64.encodeToString(salt,Base64.NO_WRAP)).put("iv",Base64.encodeToString(cipher.iv,Base64.NO_WRAP)).put("data",Base64.encodeToString(encrypted,Base64.NO_WRAP)).toString(2)
    }
    private fun decryptBackup(payload:String,password:String):String {
        val obj=JSONObject(payload)
        if(obj.optString("format")!="daftar-hesab-encrypted-v1") return payload // backward compatibility with older plain JSON backups
        val salt=Base64.decode(obj.getString("salt"),Base64.NO_WRAP); val iv=Base64.decode(obj.getString("iv"),Base64.NO_WRAP); val data=Base64.decode(obj.getString("data"),Base64.NO_WRAP)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.DECRYPT_MODE,backupKey(password,salt),GCMParameterSpec(128,iv))
        return String(cipher.doFinal(data),Charsets.UTF_8)
    }
    private fun showBackup() {
        val root=base("پشتیبان‌گیری و بازیابی")
        body.addView(label("حالت فعلی: ذخیره‌سازی محلی و مستقل از اینترنت",15f))
        body.addView(label("اطلاعات حساب‌ها در پایگاه داده داخلی گوشی ثبت می‌شوند و با بستن برنامه از بین نمی‌روند."))
        body.addView(label("برای انتقال یا نگهداری امن اطلاعات، فایل پشتیبان JSON بسازید."))
        body.addView(btn("ساخت فایل پشتیبان رمزگذاری‌شده") { requestBackupPassword(false) })
        body.addView(btn("بازیابی فایل پشتیبان") { requestBackupPassword(true) })
        body.addView(label("فایل خروجی با رمز دلخواه و AES-GCM رمزگذاری می‌شود. رمز را جداگانه و در جای امن نگهداری کنید؛ بدون آن بازیابی ممکن نیست.",13f).apply{setTextColor(MUTED)})
        body.addView(btn("بازیابی آخرین پشتیبان خودکار") {
            AlertDialog.Builder(this).setMessage("اطلاعات فعلی با آخرین پشتیبان خودکار جایگزین شود؟").setNegativeButton("انصراف",null).setPositiveButton("بازیابی") { _,_ ->
                try { val json=openFileInput("automatic-backup.json").bufferedReader().use{it.readText()}; store.importJson(json); toast("پشتیبان خودکار بازیابی شد"); showHome() }
                catch(e:Exception) { toast("بازیابی پشتیبان خودکار ناموفق بود") }
            }.showL()
        })
        body.addView(label("پس از ثبت، ویرایش یا حذف اطلاعات، نسخه پشتیبان خودکار داخل حافظه خصوصی برنامه به‌روزرسانی می‌شود.",13f).apply{setTextColor(MUTED)})
        body.addView(label("توجه: این نسخه هنوز به اینترنت یا سرور متصل نیست. برای پشتیبان‌گیری آنلاین واقعی باید بعداً سرور ایرانی و حساب کاربری راه‌اندازی شود. هیچ اطلاعاتی بدون اجازه شما ارسال نمی‌شود.",13f).apply{setTextColor(MUTED)})
        render(root)
    }
    @Deprecated("Deprecated in Android but supported")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        if(requestCode==7701) { super.onActivityResult(requestCode,resultCode,data); if(resultCode==RESULT_OK) data?.data?.let { savePhoto(it) }; return }
        super.onActivityResult(requestCode,resultCode,data)
        if(resultCode!=RESULT_OK) { if(requestCode==createBackup || requestCode==openBackup) pendingBackupPassword=null; return }
        if(requestCode==captureBankCard) { val captured=cameraOutputUri ?: return; bankScanTarget=captured; beginCardCrop(captured); return }
        if(requestCode==cropBankCard) { val resultIntent=data ?: return; val cropped=UCrop.getOutput(resultIntent) ?: return; readCardWithOcr(cropped); return }
        val uri=data?.data ?: return
        try {
            if(requestCode==pickBankCardPhoto) { try { contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_:Exception) {}; bankScanTarget=uri; beginCardCrop(uri); return }
            if(requestCode==pickEntryAttachment) { try { contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_:Exception) {}; val id=pendingAttachmentEntryId; if(id!=null) { val name=contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use { c -> if(c.moveToFirst()) c.getString(0) else "سند" } ?: "سند"; store.attach(id,uri.toString(),name); autoBackup(); pendingAttachmentEntryId=null; showFinanceHistory() }; return }
            if(requestCode==pickContact) {
                // The picker grants access to this one phone row only, so no contacts permission is needed.
                val projection=arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,ContactsContract.CommonDataKinds.Phone.NUMBER)
                contentResolver.query(uri,projection,null,null,null)?.use { c ->
                    if(c.moveToFirst()) { personNameField?.setText(c.getString(0) ?: ""); personPhoneField?.setText(c.getString(1) ?: "") }
                }
                toast("اطلاعات مخاطب انتخاب‌شده وارد شد")
                return
            } else if(requestCode==pickPersonPhoto) {
                try { contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_:Exception) {}
                pendingPersonPhoto=uri
                toast("عکس انتخاب شد؛ برای ثبت، شخص را ذخیره کنید")
                return
            }
            if(requestCode==createBackup) {
                val pass=pendingBackupPassword ?: error("رمز پشتیبان تعیین نشده است")
                val encrypted=encryptBackup(store.exportJson(),pass)
                contentResolver.openOutputStream(uri)?.bufferedWriter()?.use{it.write(encrypted)}
                pendingBackupPassword=null
            }
            else if(requestCode==openBackup) {
                val pass=pendingBackupPassword ?: error("رمز پشتیبان وارد نشده است")
                val payload=contentResolver.openInputStream(uri)?.bufferedReader()?.use{it.readText()} ?: ""
                val json=decryptBackup(payload,pass); store.importJson(json); pendingBackupPassword=null; autoBackup()
            }
            else if(requestCode==4103) { val bytes=pendingPdf ?: byteArrayOf(); contentResolver.openOutputStream(uri)?.use{it.write(bytes)}; pendingPdf=null; toast("رسید PDF ذخیره شد"); return }
            else if(requestCode==4106) { val bytes=pendingReport ?: byteArrayOf(); contentResolver.openOutputStream(uri)?.use{it.write(bytes)}; pendingReport=null; toast("گزارش ذخیره شد"); showReports(); return }
            toast(if(requestCode==createBackup) "فایل پشتیبان ساخته شد" else "اطلاعات بازیابی شد"); showHome()
        } catch(e:Exception) { pendingBackupPassword=null; toast("خطا در انجام عملیات: ${e.message}") }
    }
    private fun toast(s:String)=Toast.makeText(this,translate(s),Toast.LENGTH_LONG).show()
}
