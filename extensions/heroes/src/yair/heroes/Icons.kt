package yair.heroes

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64

/** Icons kept in code: an extension has no resources of its own. */
internal object Icons {
    /**
     * The notification's small icon: the flag of Soldiers' own icon (icon.png), as Android wants a notification's icon,
     * one colour on clear: the cloth and the pole solid, the stripes and the star cut out of it, so on a dark status bar it
     * looks just like the extension's icon. Made once from icon.png (96 px) and kept here, since an extension has no
     * resources of its own.
     */
    val flag: Bitmap by lazy {
        val png = Base64.decode(FLAG_PNG, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(png, 0, png.size)
    }

    private const val FLAG_PNG =
            "iVBORw0KGgoAAAANSUhEUgAAAGAAAABgCAYAAADimHc4AAAQ/klEQVR4Xu2dd8x0VRHGH7CBYAOxoSiCWFCxowI2UGMh2BOVP4ia6F/GmCiJMV" +
            "aixh5bojFGDPgX9oKKXRQVe8OGFUWwgChNyjG/ZR4ynPfcsvtu+2CfZLP77bv33nNn5sw8M2fO/XYqpWiD1WHn1V16A9ClgOv1/G2DOWKnARe0" +
            "k6SNj1og8gxA2MYRku4fws/fbzBntBTwbkmnSPqupKNDCbikDRYAuyC7mptJ+qOkm0QM+JI0mQ0o6soFXP86jzoIX1/SpSFwfP9l13kJLRgIPA" +
            "Oh2+fzfm33/77HfM8tmIjwnj9vG7UCrs2wsJn1CBGXmgU6LYiLdt0+19QYowAGvCPOhCxwBGQh5Vi2m6RbSLqjpN0l3T7e/RvOcYWkv0n6p6R/" +
            "SDpL0r/j+wx+i1KycgcxpABOuiMFX8Zrg7k8CQMg4AMk3U/SgyTdVdJ+oYAbD0rqKiDc8yX9RdIvJP1c0vcl/VDSX6XJNQ3GYfLSKcOaBe0h6Z" +
            "eS9oqzfDIuckJccB0Ts64bxRrvKemRweTuI2nvDkFnd1QnnjlOdFUO/iPpDElfk/RVSadL+vsYpfYpgIEw7fYMi0HL3BRaXuWsyFaOe8gCu3UI" +
            "HKEfKukeDSHU4/f5hlxtdmO+po+t86R/SfqOpC9K+oqkH3fFmz4FcEFrnKz4B9XN4L6m8nczog6eCD3jLiH0IyU9JAwmAyptgSGooaSS818YFB" +
            "y3dcOBGMi57e5A6xoflvTsVj7VFwPsbriB94cr+pykb0n6feXvHIDAdthFnu6+vq3cs47AiUE8KlzLA0NIBr+3khDGDSqFkecw/l9L+kO4jrMl" +
            "/VnSf+PYWgHI6baSbiPpbuHKDpR053DX+RrOn2ycu0TsaWJMEOZE+M77RmniEkk/lfRlaZIp45pgBzkAGaZqQ+ijhVggwRKXgms5RNI+1QntVl" +
            "AawshWjlCZvd8Mt/ATSX9qsJgWcMEGPr7GzSOYYxAPjjHuWykdY2AMTQzFAG4Ii4GGYQG+wYzzIkB/OxgBA8XCoGrTAoNA2bAVLAyXws1xUzkA" +
            "5mnP97UhwVCoZ9lAoI41snHU+UD28UadmNbxB2Dt9w4jeYI0CfzEUAyW77eUdMYqACXcNEaSra1r3eDcYAG/kyYMAdrGdxzLMXZT1JxuJ+mWkm" +
            "4l6Q6haG6kRt91L5D0PUmfiqAHPcwzMnN0C7tmO7MgEwLOV8cn2OTDI894a1zgGtcdE4SJAe+S9ICwyGxtdQBqWeMsQEHZwlrnhXdj4bywdv6d" +
            "YZJg9zYGfQnnGIW1kr9eDCnAJ8QHY80EoMMkPVrSQzt4NYLLgTjfVH2DrZsyr685N7HnR8GziT9wbZIiI+cDfSWGLCTg3w5Ra9NU38OY4zxDQD" +
            "07JhirAPwwwTYLDIp2UMwMGAk++04jaN5Y4FZgKvDpr4eLwQgy7Mdb/tjoyxtqwLAyjTT3v7iDZBgex9QMcKwCCCYkE3Y/LX93owiW8HICDlko" +
            "cQOqtqs0+TvvHOsaC3SPQRMjzol3rkMg/03EjYwx9ZZs4S3FsOaBoZCkYTTUf5jhCJ84BOviPj1GzsFMg+lBOH4VJIM4g4Ew9hpmYYNFumkVkK" +
            "P4UADKFsgNEVipuWQFmHd3rTvUwbPLTfRNdYRK7QeXyQuGBaObBy4KZVAPguaeGkqpa0JW5haMVQAuCMsETV8WFpMTKburrt/Xlp1LAWMy7K4a" +
            "EDON2fdESY+VdHdpwtdr5NmRKWYrEOeY4vvy9TM452+lCSWHkZG0kuR1YqwCHITBtP6udUM1xjIMK6l2LZSUSdSeHLQPt5dhX55n7TxQB+I6H8" +
            "F1QY8pZh6f1g+uxhgFcLPvCKr3jaiTZPiiUwegAWRhWYAZJGdY+NMlPaLRx4QbmLfAh5AVYvcJtpWIQf/+FwGVBXumFRU+lEHpukaemrbsPlpo" +
            "upnpXcttEdCp+xwer3tFUH9VBHrGwmcnh2Nm3qJhIyA+kJBtyYSHakGAG2EqQTtZOeL1zIgFMAHaV1AGNBX/B2Ub4tQZXTGCDBn/fXAETxZS6u" +
            "D5QUmvTieD2dBKwzmHqp7LgGdB51jGliKgYNRoLCwsuqU8ilxYIlQNigaVhM9TH2eBos5uoaUImncKbCgXyguV3T/aY2pfzjm4MRgIAoe+unSO" +
            "gqgDwbZyYF0VbAjMAGLUTDMgo2YqZivWNELk9ZjqjhkIisiuiGPg3MysLtTB0wvqWNQbgoNzHrg8fJySMt8ft0azoBddS2xj4ADHTMiJB8LG97" +
            "l4hhD5O0yFJU+qg7z4jPCtRB9HvOFFbmBX5sSP78GZkt4eVk6NnnoQSgBvi7IJ4PceS/0+jZtcGLajgBY4H8JGKbwckHMFsv5sRboEwKzgRV3f" +
            "5/E73/O7l0Ss4dh3hsuiYMjfcE3HxmdntfV5PLYx9HehGBOE54ExjMQZ8s8ifnBMFpD/zlrDx8L6WQMGJ4WyiQG4Iv7NTCCm+DjD5yW5bP19qV" +
            "iWAoaAO0AwBG2oJtS3Dw6wLBQ9Lf0wB94XD5yDNQhKCKxB5PXvpWJdFABy4oL7savKNNU1/q7qZw7yzthzXcbfcS1IgRnVylzRuiiAWIEwKCG8" +
            "VNJrQiGUFvg3uQW5CJ0FfCZ4nxiBPAsRAVOxJBdgJY4KJx0JrLxBdd8S7gmBvyyqt6vNGdghU0qZ5AOllD1KKeeWq3BlvF9SSjmr+m4R4HpXlF" +
            "IuKKXsE2Pas5Rydlzs2Bgj4zxuYACvS799Rfz2nFLKXnHeveM6XNP3uQhcHic9NcazcxrXRPbrpADgAZ+YBnp0KeWMZCj7lVIuLKVcFi+O8cvf" +
            "XVRK2T+EzU2fWUo5Jp3z+BCMr7co7HAKsBKwykNDYLuVUvZNs/SkAeH5pj+SlHZAKWX3OMfBMdMWLfxsUJ0zYN55wLxAkHxznMyLHvht+oKeOp" +
            "DlEgfw60+J5i2OoyzC6hufoadrc99rM5AEC5Ai3PNDaLAiAi/ZrxnTEE1F2Pye48yqnhedHasNvAnrqABgWkjNHyAwBMm/68SqBSd+LCTBgExl" +
            "KWHn868c66gA147IaF+fFlVIul4Z/x6q45iavjaWBM3/KdJRld1SlVwV1lEBtvCXR3ujhcX7e6Lc3SdAK5C1CVwQv6Wwx6xA+KwfuKq6cqybAu" +
            "ybWeT5UAiNjgbWVBEsLZIU4lzPaRX5XNYggaOkwb8/ECUOjnufNGnQdaxZLdYoEcu07ZDE2U8O2nl44zsStwz/+5T028PiB59N3x2xyQO2wrz8" +
            "hGQUR0WSdXEp5fRSyq7B5Q8spZxXSrm08Tq/lHJQnGOXUspppUyO5/xHpnzi40tQwmAiNu2S5BgGMgvMeqj3sPbrbjPKzdRwcCPUrVjyZJEFV0" +
            "Xpmb/lUjfnwe3QqIuLYT2AFToKcrhbcgq6tAEMibZHWBIYUzKfFnNfklwUHDip9bNrxWj19QOE2dfw5OIehTvWp1tg7ZouD6ip48bSsS7VUKwV" +
            "62VBnkyVzjIH2tyuYsGzE5HPLGs+LoIzrY9fCAtHoHRxs0yJFZpseAbzzk4bekP5vDIysi4KsAtA2C8aYYZYLS0xsCJyA9wJC/Jsq0Wg9H/Su7" +
            "QOrSm9WJnme4DFdr0QOKBOhKCp+T8nvqPMQAzh+zeG8Pl961zEBHKD3EDAd13XzQv6/Gaw63ks1mkGGH1Wa+5OSyLbUmmApefmubFpENASc1QI" +
            "k0Zd4M4Lu6B53Xdum3FzwVSY10CWCceGN0n6fEq0uBdYD99ngbszo1YsbIhsGWbFi2op7S68u3bEtTgvTApGRnsk7o3FfBrVaACrvUjuSR3Ejq" +
            "gAMxye9fDCVLbmxl8Qm0MQYN67y45Nui3IsFmIp9UeobMuPAs4NwphDOydI1vnHUVlmdpVddauxuYBWIsbnxbBl6eFbwifT8sfFkmL4mmxEwf/" +
            "jsAJxDwugL5Vink17DbqXCKjvt9WpzYgJ6GXlSZcGohRiNtmUDr/3lLDGqsAdrLQzeYOg7zHdpnIrqUeAzkDbeAfjZ0qded27rrYbiu921/8zr" +
            "jqJmM2hSD0Z4RRHJPi0dUYqwBa0unXyX2cvmjLiuYFF9ucKNV+nKSNHZMnR4c2syDDbSxzYy09sDJs5bXbqRvNJhizQYMD2fLDdGc3JFtUea8f" +
            "/ZKtIFvI5DoDGsn9PB64g2cGroUdJ5+JnZM8goCgafiYLjdh1Bac4bHkRLDlhvKYW8iG2XqMw1QK4DkR7NE1mAkkQ2x6QxlksLSZd8Guo8YQda" +
            "Ouw45JgicNuARP1nczxuxIzMJouYtZsW23NnYGIGD8K1PayUoGBS3oGUph77C3fzJLvPe2D1g27oMFE3w3guZ6fu5EjSHXkgXe6qKDxTA2WAyB" +
            "kvZEMxjKG/zd7YrMfIp4xEHGBqPyVtXW8zDyHrqhlbupaCgny89rYLpzo3xPRkqk55XBzaEAWshpT3fnNFaI0MlUKapxcwg/u5MMC9wzqTWlPR" +
            "5QGwlbVWnGhS4Sy2ArKMCJ2izAYCgeYizMUBJCNpLnLbeeIZ0ucewMoESMC7LAW64ku5MhH9yF2lV0uS6jy+fjInGbflwZG8fZoF2DcZq9ZN+f" +
            "4ezZccDJWQ2MAoVAWHh2BQrJld0mxioA90Lnsts7xtK4OhgD34jXAPK7P49RUD0LcCM83oZ+UnID5y2Ghe1rWHnT1sNsFJlZcY46qcVtkX9AGH" +
            "jhUsE17nFMJswBBFtv1e9yDS1W0PpuGuQZ4VmV+TZ7xChH83hlys+4u5bAbbX107MAbhAXiD/HDbKGkOHdPbSzk2wxk7yZJCM/iw6FUKag5M3r" +
            "SbHZcEszwNg8wI8U8BZVphiBqA4yDkDWsv/eZ9l5anvGgJYbI47gwx8fGacfgmQMPcsIAbMgTymbd4Iqq2dsIkTw3gLVAm6NNQfXgSAcfiYGmw" +
            "pr5briipGz8oaBzJwJU4pgiucbRQFsTyXVJz7g7+ps0KiFnGdGn3IQOFaOSyG9h2ERUDP8UL6WGyDA81gbkjUIAjsoEXYXsgFk9LEZjqGtniCP" +
            "kClFkDfl3AE5PWw7CsByYDSmZrW2sRwzAiyLFyyBJT8KXvW0zmCgpO3QP55iQvcb1gX1RfhM/VoYuSSSs2PGgTEgcAwD4dcFt5zg2RDqeFQjCz" +
            "PHtVZOwd9tNJAAXiwWzVwLIhnCP7qwBLK/a/lDA9flR/5yDOfi3/hShM70xFdCUyn1tnx0Dp725VkgbMigCPfpEDpkISO7xUWUJKwQB/OaHDCL" +
            "mSFk7Vtm+xgWxBR/VmycxvdC79xJkF2Sp6kDZ+blY+GkKZ8LAdZMBb5NPPpElCTc6QDMvXPhbpnIChnMuocU4Bsns8V/AugdrAifTIQnqakF5F" +
            "kylgXlQbfO5aeOsOhOiRlK5+VJMLYGtAr43ppxZOjZ0URv9lgxvVnAqDVqf0eixnMzCUR+mOmsQLAwE5gK1+flmFK7FrAIt7I0DCmABIIHH2XY" +
            "tSD8VkmAYEogpbbC8x5ooGItAT+PO8H/u7mKGEETFqUMZhishWVBFFBvVc1WPnZmrT2GEjHvVs+Wn6dSKwBB83jVdaFpYYHnzLOPDu6QGFIAN+" +
            "+2vhZsiX1KATXvzywm+/xMC2etJ+1QGFLALGgppUamY9c6q54GLcaxwRKxUcCKsVHAirFRwIqxUcCKsVHAirFRwIqxUcCKsVHAirFRwIqxUcCK" +
            "USuAItnQ+ugGc0StACqfbPNxN9hmhiwYFjAC5zOL7/y3hcwEVqbeG9fP5eMN5giviNXgaVUog8al7JY2mDNaCsgC39LJtcF80VqQwR350QHX6c" +
            "WSZaDLBW2wJGxYzorxfy1+VXqHI9Q7AAAAAElFTkSuQmCC"
}
