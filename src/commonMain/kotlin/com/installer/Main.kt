package com.installer

import com.installer.cli.CliApp
import com.installer.platform.runBlockingMain

fun main(args: Array<String>) {
    runBlockingMain {
        CliApp().run(args)
    }
}
