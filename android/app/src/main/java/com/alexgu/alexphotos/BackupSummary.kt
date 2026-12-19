package com.alexgu.alexphotos

/** What happened to each selected item during one backup. */
data class BackupSummary(val uploaded: Int, val alreadyThere: Int, val failed: Int) {
    fun text(): String = "$uploaded backed up, $alreadyThere already there, $failed failed"
}
