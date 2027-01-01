package com.v2ray.ang.vm

import com.v2ray.ang.dto.GroupMapItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SelectedGroupResolutionTest {
    private val groups = listOf(
        GroupMapItem(id = "", remarks = "Default"),
        GroupMapItem(id = "license", remarks = "License"),
        GroupMapItem(id = "other", remarks = "Other"),
    )

    @Test
    fun selectsPreferredLicenseGroupForAnUnsetOrDefaultSelection() {
        assertEquals("license", resolveSelectedGroupId(groups, "", "license"))
    }

    @Test
    fun keepsAnExistingExplicitGroupSelection() {
        assertEquals("other", resolveSelectedGroupId(groups, "other", "license"))
    }

    @Test
    fun fallsBackToTheExistingSelectionWhenPreferredGroupIsUnavailable() {
        assertEquals("", resolveSelectedGroupId(groups, "", "missing"))
    }
}
