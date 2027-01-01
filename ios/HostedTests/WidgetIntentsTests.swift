import Testing
@testable import AIGlances

struct WidgetIntentsTests {
    @Test func widgetIntentsCarryLogoColorIntoTheirConfig() {
        var square = SquareIntent()
        var bar = BarIntent()
        var list = ListIntent()
        #expect([square.config.logoColorMode, bar.config.logoColorMode, list.config.logoColorMode] == [.monochrome, .monochrome, .monochrome])
        square.logoColorMode = .colored
        bar.logoColorMode = .colored
        list.logoColorMode = .colored
        #expect([square.config.logoColorMode, bar.config.logoColorMode, list.config.logoColorMode] == [.colored, .colored, .colored])
    }

    @Test func widgetIntentsCarryTheRefreshButtonIntoTheirConfig() {
        var square = SquareIntent()
        var bar = BarIntent()
        var list = ListIntent()
        #expect([square.config.showRefresh, bar.config.showRefresh, list.config.showRefresh] == [true, true, true])
        square.showRefresh = false
        bar.showRefresh = false
        list.showRefresh = false
        #expect([square.config.showRefresh, bar.config.showRefresh, list.config.showRefresh] == [false, false, false])
    }
}
