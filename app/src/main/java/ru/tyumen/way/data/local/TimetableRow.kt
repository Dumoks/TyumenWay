package ru.tyumen.way.data.local

data class TimetableRow(
    val routeId: Int, val number: String, val direction: Int, val stopIndex: Int,
    val stopId: Int, val name: String, val lat: Double, val lon: Double,
    val times: String, val shortTripTimes: String,
)
