package com.mochimate.maid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class HomeCookTest {
    @Test fun dinnerAlwaysSays() {
        val s = HomeCook.line(348, Meal.DINNER, null, null)!!
        assertTrue(s, s.contains("350円"))
    }
    @Test fun lunchOnlyWhenUnusual() {
        assertNull(HomeCook.line(400, Meal.LUNCH, 420, null))
        assertTrue(HomeCook.line(200, Meal.LUNCH, 420, null)!!.contains("安上がり"))
        assertTrue(HomeCook.line(700, Meal.LUNCH, 420, null)!!.contains("ぜいたく"))
    }
    @Test fun comparesWithEatingOut() {
        assertTrue(HomeCook.line(350, Meal.DINNER, 380, 1100)!!.contains("1,100円"))
    }
    @Test fun perMealNeedsEnoughMeals() {
        assertNull(HomeCook.Month(3000, 4, 0, 0).perMeal)
        assertEquals(400, HomeCook.Month(12000, 30, 0, 0).perMeal)
    }
    @Test fun parsesYenOnlyForHomemade() {
        val home = MealPhoto.parse("""{"food":true,"items":[{"name":"肉じゃが","kcal":400,"homemade":true,"yen":280}]}""")!!
        assertEquals(280, home[0].yen)
        val shop = MealPhoto.parse("""{"food":true,"items":[{"name":"ラーメン","kcal":700,"homemade":false,"yen":900}]}""")!!
        assertEquals(0, shop[0].yen)
    }
}
