package com.github.dm17ryk.smartaikeyboard.update

import org.json.JSONArray
import org.json.JSONObject

/** GitHub's list of releases (`GET /repos/{repo}/releases`) read into [Release]s (#335). */
object ReleaseFeed {
    /** The releases in [json], in GitHub's order; throws org.json.JSONException when it is not such a list. */
    fun parse(json: String): List<Release> {
        val array = JSONArray(json)
        return (0 until array.length()).map { release(array.getJSONObject(it)) }
    }

    private fun release(o: JSONObject): Release {
        val assets = o.optJSONArray("assets")
        return Release(
            tag = o.optString("tag_name"),
            prerelease = o.optBoolean("prerelease"),
            draft = o.optBoolean("draft"),
            // org.json gives a JSON null as the text "null".
            notes = if (o.isNull("body")) "" else o.optString("body"),
            assets = (0 until (assets?.length() ?: 0)).map { i ->
                val a = assets!!.getJSONObject(i)
                ReleaseAsset(a.optLong("id"), a.optString("name"), a.optLong("size"))
            },
        )
    }
}
