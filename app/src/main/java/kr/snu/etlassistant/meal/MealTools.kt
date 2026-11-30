package kr.snu.etlassistant.meal

import android.content.Context
import kr.snu.etlassistant.etl.EtlException
import org.json.JSONObject
import java.time.LocalDate

/** 비서 도구 `snu_menu`(읽기 전용). 받아 둔 메뉴가 충분히 새로우면 그것, 아니면 생협 사이트에서 받는다(날짜만 보냄). */
object MealTools {
    fun call(context: Context, args: JSONObject): JSONObject = try {
        val today = LocalDate.now(MealAlarm.zone)
        val date = MealToolLogic.date(args.optString("date", ""), today)
        val meal = MealToolLogic.meal(args.optString("meal", ""))
        val menu = MealRefresh.get(context, date)
        val settings = MealSettingsStore(context).load()
        MealToolLogic.result(menu, meal, args.optString("restaurant", "").ifBlank { null }, settings.restaurants)
    } catch (e: MealException) {
        throw EtlException(e.message ?: "학식 메뉴를 받지 못했어요", "meal")
    }
}
