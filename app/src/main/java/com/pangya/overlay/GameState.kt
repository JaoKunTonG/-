package com.pangya.overlay

object GameState {
    var screenW: Int = 2400
    var screenH: Int = 1080

    var courseName: String = ""
    var holeName: String = ""

    var targetDistanceYd: Float = 0f
    var elevationM: Float = 0f
    var clubDef: ClubDef = ClubData.find("1W") ?: ClubData.clubs[0]
    var clubName: String = "1W"
    var clubMaxYd: Float = 287f

    var shotType: ShotType = ShotType.DUNK
    var powerShotMode: Int = 0 // 0=Normal, 1=1PS, 2=2PS, 3=+15y

    var spin: Float = 0f        // + = หน้า, - = หลัง
    var curve: Float = 0f       // + = ขวา, - = ซ้าย
    var slope: Float = 0f       // องศา/ค่าความเอียง
    var groundPercent: Float = 100f
    var rollCompYd: Float = 0f

    var windSpeed: Float = 0f
    var windAngleDeg: Float = 0f // 0=ต้าน(ลูกศรชี้ลง), 90=ขวา, 180=ตาม, 270=ซ้าย
    var autoWind: Boolean = true
    var windDebug: String = ""
    var windConfidence: Int = 0

    // ค่าคงที่ฟิสิกส์สำหรับชดเชย (ปรับให้ตรงกับตัวอย่าง 5m@47° = +7.3y / 5.7y ข้าง)
    var elevationFactor: Float = 1.0936f
    var windFactorHead: Float = 2.14f
    var windFactorCross: Float = 1.56f

    var ballX: Float = -1f
    var ballY: Float = -1f
    var pinX: Float = -1f
    var pinY: Float = -1f
    var autoPos: Boolean = true

    var lastOcrText: String = ""
    var captureStatus: String = "กำลังเริ่มจับภาพ…"
    var ocrStatus: String = "รอ OCR…"

    fun hasData(): Boolean = targetDistanceYd > 5f && clubMaxYd > 5f
}