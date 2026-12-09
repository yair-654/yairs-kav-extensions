package yair.rush

import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.util.Base64

/**
 * Rush's icon for its notifications: a one-colour runner for the status bar (Android draws it in one colour) and the
 * full icon beside the text. Both made from the extension's own icon.png and kept here, since an extension has no
 * Android resources of its own.
 */
internal object Look {
    private fun icon(png: String) = Base64.decode(png, Base64.DEFAULT).let { Icon.createWithBitmap(BitmapFactory.decodeByteArray(it, 0, it.size)) }

    fun small(): Icon = icon(SMALL)
    fun large(): Icon = icon(LARGE)

    private const val SMALL =
            "iVBORw0KGgoAAAANSUhEUgAAAGAAAABgCAYAAADimHc4AAAK50lEQVR42u1dfYxcVRX/nTfT7fJVCimlWEK6pNSiUhCDWFoaQwQs1WBEY/wAEg" +
            "kSICWhoiagxkTEyIdEIsFEPtJUhQYLMSTaIFahAg1FrEKkW7AF1hawLcUCtbs77/38Y8+tJy/ve96b2Zm+m0xm583c9+49597z8Tvn3AXqVre6" +
            "1a1udatbV5ocbBMmeWDOIsKaAZ0jegMARcQPfdeMul638ojfCH2eQnI6ySNC1z2SXr0DyiW+JyIBySMBfB7ApwGcDOBoAC0A2wE8DWC1iKy3fe" +
            "qlWwLx9f0rJF9henuY5JyoXVO3nPLeEZDkzYbA4yRbJH2Sgb58ve7rb3aQPMMysG4FZT7JbytRxwyBk9q4vv+b5JAysmZCQeKfaYgaMHsb0/fH" +
            "aga0J/fXKiFbzN9cn0/W+qAY8ecWWPlhURSQXN0JBvTTFnNzWQSgCcBv4z4C4EySU0XEt95zzYD0Nrck32imvir1l/qRAYMl3WcKgIFObdt+an" +
            "sAlAGy7QPwrlMxNQMy6GF9f15FRlGxEei9XgWwk6RUiZr2EwMcfvOk7gKv4MqlMu9RxYRqKyiT5hQhyYaIvAVgpRLRL0j8cQA/DzG2bll8AX0d" +
            "o7hOXmdsVN9/2HUnTF3xUl5dgiOWkNyfEZLwDRa0lmSTZKPTY7eE96pgZgfn0NT3c0m+GYIZxkMvC9StJnloJ8crCZOYVpICooi83ekgjPk8Hc" +
            "D1AC7DRCAmqv0DwK0icp9bMJ2KF0tEsHoagJ8BOEddemnTNAwAPAPgcgCvT+jLaiJOjnAkZwG4AsASAPsBrAPwuHrJCwEcA2AMwFa1mp4QkXFH" +
            "g64E643svJ3VtAerVGwGjDuV5GsRz3+J5AlZY8cdjwmb+OnTAE7X1dssyT4ngB0iMlRxqslUAH8B8AFd4Y6ovsIKWwB8BMCo8REIIOhWiooXwY" +
            "xHdbBTdQLtvhymsq7CldbUuZyvxG/pM90YBvTaPABni8i46qaWiPjdzA+yKzzQlXQTgMMBLNXBeyXogPUArtP7ByWLHU8JCpIXp3i/AYD5AH7X" +
            "Exkh6tSIcXDyvFw/qWhcDfP5CJKXkXzPBNzjIl2XWFN1UmcVlKng22WEG5e9D8kTSX4vQ9qJY8hukrOK2Pn67IZjflk0akZhKg5DKWv1tpP259" +
            "IKRaRlxrUIwNcAXATgMKNoGylI6V4Aow43yoIVGdPUT/M5+ja/Rz8PkvwCyT9GxHCzpJ243zynfkKqQRB6/kUkHyD5BMmVJM/rSv5QJzChkJiZ" +
            "TfJbJDeHREqrQODd6YEXSB4fpwtCyV2zSf465n4/6BgTylKoaYN1zyA5k+SdJN8KEbDVpkPoQLctJIfCTAit+s+R3B56tsWTSPLCdpS6FCDgUW" +
            "3ogj1JWIthzrEKHZxk5LuUGL9w+uIVAEtFZLMjoIi0FAe7RfVMnH5p6XgeE5HzNRbhV+nizyf5uFoSu3Vl5nntJrmR5MfidoLZ9mt0de1vI78n" +
            "qzjaTnKBGcPHSb5o9EaQolOGOyF6GiSfKmniW6MgX0P8pSFRUWVzTNhJcjHJ70SIqqS+PsmN7ViMzQzoYqBb8oOKr3gFvUjnFQ8BmCUiW3UXUA" +
            "dPkoMAbtffeiXGiuPu1dDvZ6i3bvs0M4ixAQAPm3u1So0Jq73sAXgHE4UMAzqwIphQU/v/HcB2R3Q3eLWnvw7g/SlEC3LGetOC8/b7IAPzabCm" +
            "DQDu0Ln4lShhg5K+D8CPFSnNq8DdBIcBXCciw+a+jgBzMJFSckhCWgnN9TEF+tLGsQnAaSlMzau8AWAVgOUi8p9OBnAQgfVkxoVi7Hwn+x9KCa" +
            "IHRmmuIHmb8Qfifvs2yWkkbyqYrm7vN270xSVRc5n0GFG4EC5C8SYR3yf5Lsl52ufZhD6O0KvMs75vfh8UUNQk+VuSJ5aFb3XVEzY7aFC93CAB" +
            "UnCr77va9+zQSo8zEc/T5wxov+tzMsE9978krw0H/fulmuWGFLPP2eLDJA/VPnck9HHE/yfJqWYBuEyJFRltfPfdBpIf7mYpa5VxhiEVK0nEcC" +
            "JgmfY9nORIiNhRq/ZHETCDY8JVpn8rRtYHqjum9M2qL6B43fWHjNi6MKO+ODXK4zZM+GpEH9deJHlOVvyqV4n/iRyKd8iAdA+GVmoUwzYkIbCG" +
            "CctIbgoFbH6ihd3QDLn+KmY3DPhlAiEtMW8wq/84knsTFLC71/I0sWHGISQXkFxIcma301Q6WUy3PmEHOJ2wWa0kJ4evTFC+jiHvkZydEfpuVB" +
            "E+nezp6W5ybxrXPwpuEADXish+c/3LCV64gwL+AGCHwsNBWqjUmMMN9Wj9yXCMTSdE0GdMcXTLyHyX0bxGfzegRPpQiv3udtIF2m9q38nvCsTQ" +
            "3THE3KLy3jPiZ1WKv+DSUX5PcqFVuDUjEtLVSV6tsMIuki+T/KlThsZaOUt3h58x/cQneZeL+9YV79mC70c5yCAE+jU0kpa12sWKqZ3q+Q70lS" +
            "dbZkFGxIlWjVBWwlUFI2SWWZtc8LyrQFqHIIZGiBGZZHBILLnVf6yKpiziJ04ktUKHMi3oS7EUgpkHtTIFRZShWf33tHHqSdiv8E2g/xaSM6pK" +
            "xeyaLNdczftIblP5+2eSl5M8LCsjDPHPSgi4hOGKVgGxNELyCmORNXod2TyZ5BsxE3+Z5DfcqjNy2ItJwM2reJlDTIXhj6cc8NaTCtow4E+hXJ" +
            "6o1fkGyRttqZBlhDE7r0whvoMqtpH8FMl1EdGwvPrhxp5jgiHcSSZPJq0OlyT3aFBlfkg0NVXx7s4YI/iS6X+x1oEx585phe/XM+LIyOvFKSHC" +
            "uO2/T3XG6eae96aYnY5Y68xBrG4hTNPY7zs5xdKBJKtuFJeXsQPmmDTxIts/IHm/ET1BSr9RkqeEFoE1f+fp/ZgxBuy+22ViAT3HhN8UyOcMcp" +
            "qYblfcGuPESSgEea4GZ5gRwniN5CE9xwCd+PEmqTVvDk6QIfXc7a4RFTVeQsTLsztDd9ZIhvqxtZ1WxF4J5UeBvv8LwGIANwPYif9X2fsZKiPF" +
            "pDCmHSXzTRHZqxX3jBuTYv0N/XwXgDUJR9i4+zzbs8f4hIC14/Tk2lcjFF07Wcy5a40NoPdkgnXUKqPYYjLWdU0neU1INPk55b4TT2NG8Xo5Pf" +
            "SjTaVNECP/R03FTG8jphHKcJDkpca7zaOA3W9uK7D6nR5YlGBd+SYVpb9iBhGM8Eh+1njNaQV3zo4fIXlkXjzfeNbXJPgW7toDfRu4iUIcNS/o" +
            "kZiSU2vvk+QXixDH7IBfZGDAir7LgMtSNa/5OL8yJ5eH293trEzdNS8kpDK6a0sOqtBlGA3VrIc7FTndpXHiq4uWyBoH8QSTaREk1BHM6CkHrM" +
            "Io2oAthS1KECN+lmUwPzd0i/jNSXDeZ2BWrIjIGCbKj9Bm7a0j5hkJxw+7a8+hjUK7nmZABCMOnNvWZuFzEGJA0up+BpPgwKZJcwJuSYf3BVr2" +
            "ekoCA5q6C/7arVNyvT7/F41zAcyOmasj9usAXqr6lPSDjQFuXqfp30kA3PMisk/LZmsGlNw+mkEBdxUB7VcGuBWfVFTurm3slvjpWwYYURL3P2" +
            "CoJucYgL/VDKguS29HTBGIOzhkG4ARZzXVDCh/Xvfo34GJzPnmsKWV6mvUqesVxqrjikAe0Soary7gqL4I5FKtnBnWU7+W2yrJmlqdi1V7cd/V" +
            "rUPQd56ahbpVuBvqVre61a1udet2+x+0KiSX4wMmiwAAAABJRU5ErkJggg=="

    private const val LARGE =
            "iVBORw0KGgoAAAANSUhEUgAAAIAAAACACAYAAADDPmHLAAAaSElEQVR42u19e3SU1bn38+z9Xmdyh3AVUFFsTdUgtKItn7CUilQp" +
            "oDOGIHIpF+9Wa09PPZ9O5lw+e1sWvKBYUbwgOlOFpUjxQpNzllIR06ASWuuhKCAIAQMJmXlvez/fHzOjETMhISFk8P2tleUfkjcz" +
            "7372s3/P77lsAB8+fPjw4cOHDx8+fPjw4cOHDx8+fPjw4cOHDx8+fPjw4cPHyQb0X8GxgYi+eHeISP4b+QYgFovxSCSitPX/IpGI" +
            "EovFuP+WTkJEIhHW2lsyxmD79saiSGRxwfbtjUWMfcWRYvrf+0fAybLrw+GwAABYGX953MGDB69OJu3vMYbDmltaRF4woEhJH5um" +
            "vqmkuOSPFVdfUX3k7/kGkOOL/9RzL5x38GDzbx3bmUAA4LkeeJ5HnDMUQpKiKKiqKgAQ6Lr2RnFJ4c+vDU/dnAtGwPxlzur2lXA4" +
            "LJ6JrZrdsK9xQzJhTbAs23ZsJymltDlnLhE5nDNXSmnbtp20LNtOJKxL93124K1nYqtmh8NhkY0z+B4gB3b+08+/OKvx86blTU3N" +
            "HiK6ANSBxUSPiNSCgnyluKRg9sxrpj3Zmz2B7wHaIHzhcFjEVq89u2HfgYebmppdRBQdW3wAAFIQUTQ1Nbt79x54OLZ67dlpT8B8" +
            "A8ihGH/3p3secF1hIqIHQJ18T8QQ0ZNCmLs/3fNAa83APwJywfWvXDV27779/2NZlo147JuECKRhGPrAgX3GzghPe7M3HgW+B2iF" +
            "+vp6BAA41HTomrTCJ7u0u9K///nnzde0fr7vAXqtNyQgAnbf/Y9tdFx3lJTS7rz7/8ojJeNMVxXl3Z/dOn8MIkiA3iUb+x7gy3Mf" +
            "AJA2frQxCECDhfAAoGtnNyKg8DxSOB/a2NiYB4DU2/iAbwBHYMUDf4JEMikZ491iVIwxPJxo8RYvfpr8KCAHMOOWyyFgmkzKrnM1" +
            "RAQpJeUFgsptt81E3wB6MwFABADCC868oAUAP+Vcga6e10RAXFHQE2JHcXHxYQDC3pY69g2g1XpFIlUcEYVuqG+ntH2QXXymVBUV" +
            "dF19GxFFJFLFfQ/Qi1FWVkYAAIUFhc+nz3DWRQ7AAABKSlLPyzy/N8EvYGiFeDxOkUiE3Xrz9Ts21W4eCwBnSknOsW0U9DRNNTRV" +
            "WT9vduV/AQC7+eabpe8BcoMP0KDBfW7hXEkQkALQWUEIJREpnCuJgYMH3tqbS8Z8IQg6kA1sbvYQOpMNlGpBQYFSXFgwe2blSZwN" +
            "JCKsrq5WiIh190/6uSfEQMPhsFi6dKk685ppTxYXF843TVNommYSEQGgB4Ayvasp9V+UqYUHqSiKaZoBp2/f4tkzK6c9makr8D0A" +
            "5FZKOBqNfuH2X375jcHbd+5cZDvO1YxxcBwHPOERZwyFlKTwr1YElRb1ubOi4sr3cqEiCI915yMibd68OeiR+gsJcgyJ7tutyJEY" +
            "sLcVdH9dXl7ekvl7Pbn4RMRXPLfq8sam5tEkZWLAoNL3OajOZ3v3TrIs+2LO2NDmlhaRHwxySfSxaeibiouLX8i1msBjKleqqqpC" +
            "IsJ3at+L9e1bPKm5uQmY1n18UkoJ+fkFE/bv3zeKiK6sqqoCAKCeWvzVa18fef/Dyx91XXc0IgNkCDs+3gOqwmsu+P75c8eUl9+5" +
            "ZcuOknh8mffj8JVs+OmnH5RErauCMRcW/5g8QMaya2vfH4WK8q7jOHaKOGM3J2aANE3TyfNGjxp1bu3x3lGRSIRVVVXR6tWvnvLJ" +
            "nj21jm2XOo6bbP21NE03VUVp7D940HnTp07ceWQNYVlZGeXKwvth4NdFIERE2vnZ7l96nlfqOG4LIihpL6kAgGLbdosnRfHe3bt/" +
            "CQCwYMECNUNUo9Gol2uLf0xHQKa+7fzzz6l7p/a9taWl/VJHAOv2IwD279+39nujzqvL1Okd58YP2LBhS8mGd966ynYcwRiqRF89" +
            "dRhDxbFtyQ19EhEFEDGxdOlS/Mb1Bp4sJJCIsKqqikejIAGi8tHlz4YPNyefTyYSFmCbKikBgcYVvn/IgKEjZsy4orEnCWqvIYGZ" +
            "L1xeXt4CAPf0hDJ3HHY8SxV8gkdE2vKnvz2p4cDBu6WQXio1SG1+DgICTVMTlZU/smfMyP2jT+nqDqqpqeHjxo3rdo27pqaGjRs3" +
            "TnTn4sdiMV5fX0/pGF9WV28cUP+PD6cvXvL4T1xPlHlCAEmZVfsnAqnrBqia8goAJCORiJI2ok7bdCwWY/X1pZjiHw0UDodlT0Q6" +
            "3WoA6cXxjtNnk93l5uPxOAuHwyLDI154ed15u3bumVX7/nszALGfYzsgpbTTkUw7ZIaQgACRv4OIdCy1/plQsy1Oc6QA5SuBXXTz" +
            "ZWVlX8TjnDN48pk/XtF4sOkntuNMAkDNspKEyKzUoh899YuYqulTFKW5pLhwxvw5lesikYgSjUa9jrabRaNRLyMyHWxqHgkAUFSQ" +
            "XzejYuqfUjUDPWsEJ6UBhGIxHk8v/LoNG0o++fuOikSiZY7nidFEBI5ju4jMQwR+DPkGAgRV0zS3tLRk5uzKUCxSXa1Ex4/3jrLr" +
            "CQBoxYoXL2w4ePB+zxOjM9oJkQRVVd8dduopC6ZMmlDXk0aAx7nSlsXjgADxY11KCIWAOlmfjwBAK198ZcSBvfvnOp5TKSQN8TwP" +
            "hCdsRKCu10GgJCAWME118ID+P7kmdOXj1dXVyvg2jKDVrmdL/7DirqaWw3dLSZoQnpU584kANE01NV1vGHb6wFFTLrtsV1VVFfaE" +
            "EeDxHJ/SXQSuo8/LqHl/eGLlfxxqar4DEE3HtgEALADErtX4t5Xzl5ifn6/17Vs0f0Z46mNLly5VFy5c6GY+y9atWzEej4unY6vP" +
            "bjzQuMTz5MWJRIvLGAqirxohETiGaQQVjg//9KZ5N3bmaDlhJPBoYdvm+n+M9BxRRJ5HAr1OGRsnhVBRUNH4QUSs66hEPWjoiP9w" +
            "Bf2bbdsOIkumdzvvfoJNjDGk5uZmxxPiD7++b4m9cOHCp1Pt4OMgGk15g8eefP76vXv2/coTotBzvSRjjBPR1zxQWyJTT2gMeDx2" +
            "fm1tbYFA9VlVUSd1VSGUUoLruWs5uZWjRo1qassTZBY/tmpN+Y4de96xrKRgjCOR7AmpmwAQuMI1huz6f7l94VKAVAr541277nc9" +
            "b1oikRSI4B7l6CEg0BRFaThlwJCzekpkUro5dufjx4/33n538519+/SdtL+hwQZE1kWrkn1LSyft399wJyLeXV1drRwZesbjcUBE" +
            "2L1n331CeCpjTPTQ4mdaykgK4XCNP7LooceNgvyCf364ffvDJGmwbVsWY4y1teu/5jURpKYpPSoydasBZAQhJLwo0ZJw0ySXdfH1" +
            "ykRLwkXCi1r/jSN3/7Llz197qLl5vOu6FiLy7j7SjhItIBGRY9uu57qLHMcBz/OACJKIqByZU8jiPT3dMHRkuBYRE10QmeCEZQNr" +
            "ampYWi7ZEAgGVCIAApBd+iGAQDCgEtKG1n8jc+TU19dTXV1dUVNz8/+zLEsgMuzAgorOFHpKKbED/x4RkaSUjuu6DhHYHR8qAa6i" +
            "KEFFURqGDT/l3rSxyVz0AIKIsLa29ncHDuw/X9O0buEABw7sX6uA97v0ixGtXD+LRqOi/5Az7pEEQ6SkZDqFm3UnS0nEOTcACDzP" +
            "c49ex0CgaRoJIXQhqN15AV/1Eh3RF1ASERiGEdBV9b0hpw6eM2XihJ0njQ7QXVFAedmIumysP7ZqTfnOnXs2WpYFiAjtuGoCAMU0" +
            "TYYAf1ZUxUgkkmM8T7jZwsO06oenn3r6FQ0H9v0iadnjrKTVrpF1Ah4AmJqmg6Zr9198Yfld5eXlLT2tBCrHWQeoO146QGvi53lC" +
            "Q0QrO9FCiQhc17WG0r79rru24so//27xo39pv/MHJedM03V9c/iqieu2bfv8L2/UrFtHRGMc204AgHqMLeNERFLXTZMr/JPC/MAt" +
            "c6+reDkjnHV1KEWv0gGOlxL4deLntEv8iCSZZlApKsr7xczpk18TXvyHnPPRtu1kd+lEUtMN1DVtZSQSYcOHlzRt27Zt4rr1b72A" +
            "gJfYlpWEznsCIQk0QzeZYejPjjr3zDsuvPDCvbFYjIdCIdnTi3/cDODIESnHoYiD6urqimrerG1F/Cgr4VMU1eAMauZcG37qk//d" +
            "yppbWq4RUqY/Xxb3D6SRlInhZw39440LZsrq6mpl+PDhh2g7XbH4lcdXgmlM6ehxkI4ihKKopqopBwqCwTvnzZm+vDdUD7Mc7N9j" +
            "0WhU/qV2S4b4OdkWMf3imaJwZ9DggXcgIk2adE2xlbR+5Ni2RGz7yEBEoWoa54zXXHbxxdsjkQgbP368F4lEGJ6G1m03zb2KSD5l" +
            "mIaZahRpl2QJKSUzTNPUdHXdwEElF8ybM315KBTiRHTCq4dZLrZsxVatKU8mrJssK+kwlt31S0nCMEzNMPUloSmT6gAAN9f/9TKm" +
            "KP0BwCFqmwQTESiKAoFgYEXr95TuF0DEKvj5bQtnCeE9ZJqmSUTukYpdyvjAY1wxTNPwAkHj53fcMu/y6dOmbYtEIko8Hhe9oZSM" +
            "5dgULyIibEX8ZHbWj5Ix1BjCznO/ddq/Z7KELYnktZ6XrvrKQtIAQJOe2Hvh6LI/AQBUVVWJry5sFRER+8XtN9xcWJi3tKCgMCCl" +
            "RCJIl5iBR0TMNE1T17V3hg4cPPaGudf+7p6772Fplu/ByVASdiJ2/6BTR1RIQR0kfgFekJ9/19ixYxsBAF797/8+7YPNH17sOo7I" +
            "9rtEKDRd0wxde+Xcc89tjMViPCUcfe1ogUgkwubNqrh+6RMr99u2fjvjPPCF9xEiYQb03176fy6Ijhgxwu6p7N5JawDp3c8XPbjs" +
            "FsdxiDEG2STWL4kf1sybU/FMJBLRotGos+3DHVcjYwEETGb77kTEEAD6lOSv6GChKi6YXfF/V6588QnHo0mNh5qKigsLDmoKrp0+" +
            "fdq2VuGdBydbUSj04OhWRJTl5eOKhBBneJ4HjOFRid/AQf1vJyIoKysTRMTve+CxCsdxIJWgoqzHBpH82+jyc94CgKORNAIACIVi" +
            "PL3YD3wliA3FeDwePiHh3UnnATouHZMwTNM0A/rvw1Ov2ByLxbRwOOw8/vQL3xVClAshXMyaoSSpGyYGdPWPnXHb8XhmGPS4Vs+t" +
            "kdGof2EEdHPvHi56aNn/2I47RgrhfF35Q4kMuaHrn43/wahzVq9e3TRo0CC+cOFC98FHn1xkJZ3bbNtOtpOkQVVT3aEDBn+PseTf" +
            "QqEQ9ebd+43yAOnePfHosmcXI7MvOtzcTIwx0SqSkVISBc2gnpdv/uvIkSMPVldXK+PGjfOGDBlSUP+PnVe7risBssvFjKGuq+qW" +
            "ysrJW6QkiMViPNc7f06aMDAcDgsiYgvnzYgFA8aSvLx8E5EZUkpVSqkiMiMvL88MBo0l82dNXxGLxXhNTQ0gIm3bse8GRDaYiJzs" +
            "Xo+YlORYlvPt3z/0+OvLnopfEA6HRbr+XzlZK6hz7UshEQEi0hNPxSqamltudBz7W5Bq3f57QX5wyZzrws+ljwtARHrppdeH/O/H" +
            "n7yftJLB9nWD1iKQqnLO3GAwsKy87Dv/edFFIz/NpaEP34S+AMww8Orq6iIAgPHjxx/8Mg+PlFmsBx9ZvjJpORWO4yQ7WqCBCEJK" +
            "4oZhqojUkBfMu3fB3OlLENHOdAP1dAePbwBtC0Ot++kwFoulrntJL/6K51Zfumdvw2uWZTnHdvEDekSkBwIBhgh1hQWFkbnXXf1y" +
            "5u+nM3jkG0AXP8ORjZKdebFH1gqkEyzsN7HfqKsfWv+OZdnfaS9h1JFMnpQkGGOmpmlgGNrq/gNKI6EfT3q/deOHbwDdMI3ryB1+" +
            "LDsss/uXPr7yzpaWxG8TiUQ3VfCkyrc0XdMRMFGQn/fQ6UOH/3rChAsO5DI/wBO9+FkaJV9DRCezw6qqqjqUOUs9s4peeumNIR99" +
            "vP0Dy7LNo1X0dqDi90gIIlLMQEAhKT8uLMy/d96siscQUYZCIR6LxXLqWMATufir174+8pOPd30xjQswVQSqqry+qLDwke+cderT" +
            "o0ePPtRGb3+7u78TxI+IiCOii4iso4aQORYQwTRME3RV3VBQkHf3dZVX/flEtXnnjAF8MY3r1VdP+eSfbU7jQkQ0DMMAKeS2QMD4" +
            "w7fPPOvJ8eMv+Kw9Q+gs8Uvf5sE0VWshhALbskTqcsjONI6iJCKpKIrJGEIwGHi2dEDRL8OTJ+/IFQHpRAhBDBFpxz8//dcs07g4" +
            "EdiJRDJpO87wpOX86q9bPtj82PLYvWvWrx8WDodFNBqVoVCIRyIpYpceAgHbabuxb//++1zXgfbLvVFyRVEMQ98yZvT55xuG9itN" +
            "1x1N0w0ikB3vGSCGCIqUwnIc104kkpV7dzduXPNqdTkiUoSI+R6gjeFSRBRY9OBjW5OWPQQA3OzVuSgBSEoiIxAIovS8RsM0Vgwd" +
            "2O+RH//48vov5/2UKdFo2Oko8Uvf56f179dn4szp014DAIiteuWcvZ81VFm2M831XJBCJhnDTs0PIAJH07Sgwtnmb51x8ZiNG1e4" +
            "VVVRSheZ+AaQMYAVK9YU7/ps54ee55UCgnO0z4GIRJIEAei6oTMgsvLzgy/06VP6QGjKZRsBAF566fWhHSN+6GmaZpqm9vzNC2dX" +
            "VFdXKzU1NZAJ5R5/8rlJjYcO/xcilre0tBBjzOpEhw8QgWcYhlnar+jKWdNDa3p7dHBCkkGVlT+yFz34WEJIIdNE7GjyLAKCwhA9" +
            "x3YEkVQAcMahQ/+sWPTgslf69Cn5/Y7P9syXEgoAIGt/QNowFGTYNHTg4H8BIKypqZLRaFRmFL65syrWEtH6R5Y9ez2QvEsS9LOs" +
            "ZJs9/dnuHkJEam5KjASANb3xssgTZgCZxAoiJhYvWfaKpus3WknLQwStE6KPwhgjx7GtFINnk3fv+WyyEEKQJDfLfD8ASNUKBAIB" +
            "M2Aa/zZ58oQdqd0ZFa2l3XQJmA0Ai9+srY2/99etd0kpF0iShvA8uyO8CRGR5UgoeCJIiiQiHHr64F8pitKgamowVUzZ8bx72hA4" +
            "IoLrOpbneQ4RiaMcJJJzZiDSBwt/UvlAKBTioVBItpV1TKuT/AejRu2+af7Mm/v2Lfx+wDReU1VNh6MuLKGUAnRN+XtvvSfohBpA" +
            "NBqVVVVVOHXixJ2nnnrKZYauv2uahsk504lAHlmACR279wiPxiOICFRVg359+96BiFYoFGpv5Ayl088YisX43JkVm269Yc5lhYV5" +
            "P1VVVU1FClm9jCqltAIFRXUAAPX1Id8A2jKCSCTCpkyaUHfrDbMvzC8oqFQU5S3DMHTOeToUg24kTujpuq4bhhqbUTHljY4SM0Sk" +
            "eCq5pAEAKkzZxxnH7KweJeeMc84+qZh6+c7Ud0XfANozAkT0Fsy+ZuXPf7rwBwP7950cCAbWa5qmq6pmpO/z9boiqKR+lxTWivjV" +
            "19dTJyuSJQDQYavlkswdw22HVESKqgLnynuI6IRCIX4ipn/mTEVQmnhhpvRqRsXUl29ZOOvSvn2KL1E4e0FTVdB0zZRSsmM1BClJ" +
            "mGZAzc8P/GeK+MU7LdNGo1WCiJhru+d4npv1vREgccaAM7YJAODss89GnwR2gNOl3THFYjEOADj3uvCf77h1/tXDzxj2/fy84NOG" +
            "bjiarptEpABBhw0BEUWK+MEH82dnJ35HJ5xI69e/XSqJRgghJGLWljJGRFBUVFiXCwSw1xWFZs7ljN5/1eRJmwDguhfXvHbvrp27" +
            "F5AUM7mi9EkmEoSIFgC2O+JVSkLD1KF/v6KfIaKVDvGos82oACA+3fvpOQxZUXr0C8vSUqaSpMaBpflbAAA6a2x+VfARhpAZtjjt" +
            "ih/+DQBuX7Vu3X0NexpvQKI5BDDAtm2QEpKpOv+vLYqj63rQ0NTnKsNXvX6silxGyDl8OFGOyLK2lBMhcc4YcvzHJZdc0tAbL4rO" +
            "ubLwzFmdGfw8deLEnQBw1xtv/GXxR9s/miWlnM85P8OyLJASbMRUeEYEoGpqUFOVfacMGPSzSCTCOkv8Mti6dSsBALie910hBSBQ" +
            "tlWViqKCpqrvIaJMVQqB53OAbjKETFwei8X4pZdeuPeG+df9ZuyY80aVlBTdEgiY9bqu6YZpmoZhmoahm4auvzvstCETp0z54e4u" +
            "FHFiPB4XRKQLIc7zXBcIsL3iEjBNYxMAAIwbB35jCByX0TMic9XLmDFjmgDgQSJa+szKF394qPnw+QDdN349EiGMRpHiL706RAox" +
            "TAgpsvUkEklFCE8YhvpXAICtDQ3kG8DxNQQvcxlEupDjlfQPAABcO73rlTllZXEEAPj8wP5zkTGDMbSyFIwQImpAsOu0U/p/BAAQ" +
            "C4Uk+gbQMx4BiDAWj3/tCpaulmVlCKDw5HdT/aRIWe4Skpxz0Azt72PHjm1OC1zS9wA9ZwkU7lbp+Etih4jgud53Pc8FRMC2RhIQ" +
            "ASmKCipn76ZnFrCemvTpG8Bxnknw5ptv5m/YtOUsz/PaIc2ERBI4UzbligDk3xx6NC0iJQDB9l17zwSAgUTkZss4ZjKAJYX57+dC" +
            "BtA3gA7g7NIUn7CT9iiuKByReUfLAIZCk3dADmQAfQOADo0+BwCAhGWNJkntFFXmXgbQNwDocAaQu64Y6Z5kGUDfADqYAVxdU5NP" +
            "Ug4Tnsg6/j0XM4C+AXQQeV5+umKZqC0BGBEJEVRJ8mBBDmUAfQPoWPUyu/TSUYcVVflIUVVqu2iVJFcUUDmrn3zJJfvSApDvAU4G" +
            "ZIZSBc3AYsMwmJSSEFGkdj0SIgopiQzDYGYw8AAiUllZGfrt4ScXF2CMMfnoE88+1NJi3ZhMJkEIjwAAOFfQNE0IBo0lC+ZU3nTP" +
            "PZJFo7k3Us43gG4YSpVWDSGXwj8fx7hRqqurizKDqfxN9A1CpmD1iNlG3H8z30CN4BiunPfhw4cPHz58+PDhw4cPHz58+PDhw4cP" +
            "Hz58+PDhw4cPHz56Ev8fD+dKTAMykSwAAAAASUVORK5CYII="
}
