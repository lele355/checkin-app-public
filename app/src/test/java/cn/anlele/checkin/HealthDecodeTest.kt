package cn.anlele.checkin

import cn.anlele.checkin.data.Envelope
import cn.anlele.checkin.data.HealthDailyWrap
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/** 决定性实验：用真机同款 Json 配置解码真响应片段，验证 sleepStart 是否解析 */
class HealthDecodeTest {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
        encodeDefaults = true
        isLenient = true
    }

    private val sample = """
        {"ok":true,"data":{"items":[{"date":"2026-11-21","bindingId":1,"bindingName":"我的手环","steps":6772,"distanceM":4296.0,"caloriesTotal":2155.2,"caloriesActive":414.0,"activityCount":11,"activityMinutes":40,"hrAvg":69.0,"hrMax":119.0,"hrMin":58.0,"hrResting":57.0,"spo2Avg":96.0,"stressAvg":27.0,"sleepMinutes":301,"sleepScore":0.0,"sleepStart":"02:22","sleepEnd":"07:23","sleepDeepMin":118,"sleepLightMin":95,"sleepRemMin":88,"sleepAwakeMin":0,"stressRelaxedMin":59,"stressMildMin":47,"stressModerateMin":0,"stressSevereMin":0,"weightKg":0.0,"weightManual":false,"workoutCount":0}],"totals":{"steps":6772,"sleepMinutes":301,"workouts":0}}}
    """.trimIndent()

    @Test
    fun sleepStartParses() {
        val env = json.decodeFromString<Envelope<HealthDailyWrap>>(sample)
        val item = env.data!!.items.single()
        println("DECODED sleepStart=[${item.sleepStart}] sleepEnd=[${item.sleepEnd}] sleepDeepMin=${item.sleepDeepMin}")
        assertNotNull("sleepStart 不该是 null", item.sleepStart)
        assertEquals("02:22", item.sleepStart)
        assertEquals("07:23", item.sleepEnd)
        assertEquals(118, item.sleepDeepMin)
    }
}
