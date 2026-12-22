package pub.tushflix.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class TabSwitchTest {

    @Test
    fun fastFocusSequenceAppliesOnlyTheLastTab() = runBlocking {
        val applied = mutableListOf<String>()
        val switch = TabSwitch<String>(CoroutineScope(Dispatchers.Default), 250) { applied += it }
        listOf("a", "b", "c", "d").forEach {
            switch.focus(it)
            delay(40)
        }
        assertEquals(emptyList<String>(), applied)
        delay(500)
        assertEquals(listOf("d"), applied)
    }

    @Test
    fun onlyAnotherTabSwaps() {
        val swapped = mutableListOf<String>()
        swapTab("a", "a") { swapped += it }
        assertEquals(emptyList<String>(), swapped)
        swapTab("a", "b") { swapped += it }
        assertEquals(listOf("b"), swapped)
    }

    @Test
    fun clickAppliesAtOnceAndDropsThePendingFocus() = runBlocking {
        val applied = mutableListOf<String>()
        val switch = TabSwitch<String>(CoroutineScope(Dispatchers.Default), 250) { applied += it }
        switch.focus("a")
        delay(50)
        switch.click("b")
        assertEquals(listOf("b"), applied)
        delay(500)
        assertEquals(listOf("b"), applied)
    }
}
