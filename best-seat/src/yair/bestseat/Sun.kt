package yair.bestseat

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/**
 * Where the sun is in the sky, and how strong its direct light is. Pure maths on the phone: no internet, no location.
 *
 * The position follows NOAA's solar calculator (the "General Solar Position" spreadsheet, gml.noaa.gov/grad/solcalc),
 * accurate to well under a tenth of a degree, which is far more than a choice of seat needs. Time is Unix seconds, which
 * Kav gives every time in, so time zones and daylight saving never come into it.
 */
internal object Sun {
    /** elevation: degrees above the horizon (negative below it), refraction included. azimuth: degrees clockwise from north. */
    class Position(val elevation: Double, val azimuth: Double)

    fun at(lat: Double, lon: Double, unixSeconds: Long): Position {
        val julianDay = unixSeconds / 86_400.0 + 2_440_587.5
        val t = (julianDay - 2_451_545.0) / 36_525.0

        val meanLong = mod360(280.46646 + t * (36_000.76983 + t * 0.0003032))
        val meanAnomaly = 357.52911 + t * (35_999.05029 - 0.0001537 * t)
        val eccentricity = 0.016708634 - t * (0.000042037 + 0.0000001267 * t)
        val m = rad(meanAnomaly)
        val centre = sin(m) * (1.914602 - t * (0.004817 + 0.000014 * t)) +
            sin(2 * m) * (0.019993 - 0.000101 * t) + sin(3 * m) * 0.000289
        val omega = rad(125.04 - 1_934.136 * t)
        val apparentLong = rad(meanLong + centre - 0.00569 - 0.00478 * sin(omega))
        val meanObliquity = 23.0 + (26.0 + (21.448 - t * (46.815 + t * (0.00059 - t * 0.001813))) / 60.0) / 60.0
        val obliquity = rad(meanObliquity + 0.00256 * cos(omega))
        val declination = asin(sin(obliquity) * sin(apparentLong))

        val y = tan(obliquity / 2).pow(2)
        val l0 = rad(meanLong)
        val equationOfTime = 4 * deg(
            y * sin(2 * l0) - 2 * eccentricity * sin(m) + 4 * eccentricity * y * sin(m) * cos(2 * l0) -
                0.5 * y * y * sin(4 * l0) - 1.25 * eccentricity * eccentricity * sin(2 * m)
        )

        val minutesUtc = Math.floorMod(unixSeconds, 86_400L) / 60.0
        val trueSolarTime = (minutesUtc + equationOfTime + 4 * lon).mod(1_440.0)
        val hourAngle = trueSolarTime / 4 - 180

        val phi = rad(lat)
        val cosZenith = (sin(phi) * sin(declination) + cos(phi) * cos(declination) * cos(rad(hourAngle))).coerceIn(-1.0, 1.0)
        val zenith = acos(cosZenith)
        val elevation = 90 - deg(zenith)

        val sinZenith = sin(zenith)
        val azimuth = if (sinZenith < 1e-9) 180.0 else {
            val a = deg(acos(((sin(phi) * cosZenith - sin(declination)) / (cos(phi) * sinZenith)).coerceIn(-1.0, 1.0)))
            if (hourAngle > 0) mod360(a + 180) else mod360(540 - a)
        }
        return Position(elevation + refraction(elevation), azimuth)
    }

    /**
     * How strong the sun's direct light is when it's this high, in kilowatts per square metre facing it (about 1 at
     * best): it passes through more air the lower it is, so low sun is weak. Meinel's clear-sky model, with Kasten and
     * Young's air mass. 0 with the sun down.
     */
    fun directLight(elevation: Double): Double {
        if (elevation <= 0) return 0.0
        val airMass = 1 / (sin(rad(elevation)) + 0.50572 * (elevation + 6.07995).pow(-1.6364))
        return 1.353 * 0.7.pow(airMass.pow(0.678))
    }

    /** NOAA's correction for the air bending the light near the horizon, in degrees. */
    private fun refraction(elevation: Double): Double {
        if (elevation > 85) return 0.0
        val te = tan(rad(elevation))
        val seconds = when {
            elevation > 5 -> 58.1 / te - 0.07 / te.pow(3) + 0.000086 / te.pow(5)
            elevation > -0.575 -> 1_735 + elevation * (-518.2 + elevation * (103.4 + elevation * (-12.79 + elevation * 0.711)))
            else -> -20.772 / te
        }
        return seconds / 3_600
    }

    private fun rad(d: Double) = d * PI / 180
    private fun deg(r: Double) = r * 180 / PI
    private fun mod360(d: Double) = d.mod(360.0)
}
