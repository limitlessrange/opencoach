import XCTest

/// ADR 0050 A2: `token` answers ONCE, also when iOS says nothing, and within the store's 20 seconds (`OpenCoach/TokenWait.swift`).
final class TokenWaitTests: XCTestCase {
    /// A scheduler that runs nothing by itself: the test fires the timers.
    private final class Clock {
        var timers: [(delay: TimeInterval, work: () -> Void)] = []
        func schedule(_ delay: TimeInterval, _ work: @escaping () -> Void) { timers.append((delay, work)) }
        func fire(_ index: Int) {
            guard timers.indices.contains(index) else { return XCTFail("no timer \(index) was scheduled") }
            timers[index].work()
        }
    }

    private func make() -> (TokenWait, Clock) {
        let clock = Clock()
        return (TokenWait(schedule: clock.schedule), clock)
    }

    func testTheLimitIsUnderTheStoresTwentySeconds() {
        XCTAssertLessThan(PushLimits.tokenSeconds, 20)
        XCTAssertGreaterThan(PushLimits.tokenSeconds, 0)
        let (wait, clock) = make()
        wait.begin { _ in }
        XCTAssertEqual(clock.timers.map { $0.delay }, [PushLimits.tokenSeconds], "the time limit is scheduled with the registration")
    }

    func testWhenIosSaysNothingTheAnswerIsEmptyAndComesOnce() {
        let (wait, clock) = make()
        var answers: [String] = []
        wait.begin { answers.append($0) }
        XCTAssertEqual(answers, [], "nothing before the limit")
        clock.fire(0)
        XCTAssertEqual(answers, [""])
        wait.resolve("late")
        clock.fire(0)
        XCTAssertEqual(answers, [""], "a late token and a second timer change nothing")
    }

    func testTheTokenAnswersOnceAndTheTimerAfterItChangesNothing() {
        let (wait, clock) = make()
        var answers: [String] = []
        wait.begin { answers.append($0) }
        wait.resolve("ab12")
        wait.resolve("cd34")
        clock.fire(0)
        XCTAssertEqual(answers, ["ab12"])
    }

    func testAFailureFromAppleAnswersEmptyAtOnce() {
        let (wait, _) = make()
        var answers: [String] = []
        wait.begin { answers.append($0) }
        wait.resolve("")
        XCTAssertEqual(answers, [""])
    }

    func testASecondWaiterDoesNotEndTheFirstAndBothGetTheToken() {
        let (wait, _) = make()
        var first: [String] = []
        var second: [String] = []
        wait.begin { first.append($0) }
        wait.begin { second.append($0) }
        XCTAssertEqual(first, [], "the earlier wait is still open when a new one starts")
        wait.resolve("ff")
        XCTAssertEqual(first, ["ff"])
        XCTAssertEqual(second, ["ff"])
        wait.resolve("ee")
        XCTAssertEqual(first, ["ff"], "each answers once")
        XCTAssertEqual(second, ["ff"])
    }

    func testEachWaiterHasItsOwnTimeLimit() {
        let (wait, clock) = make()
        var first: [String] = []
        var second: [String] = []
        wait.begin { first.append($0) }
        wait.begin { second.append($0) }
        clock.fire(0)
        XCTAssertEqual(first, [""], "the first one's limit ends the first only")
        XCTAssertEqual(second, [])
        wait.resolve("ab")
        XCTAssertEqual(second, ["ab"])
        clock.fire(1)
        XCTAssertEqual(second, ["ab"], "the second's limit after its answer changes nothing")
    }

    func testResolvingWithNobodyWaitingIsHarmless() {
        let (wait, _) = make()
        wait.resolve("ab")
        wait.resolve("")
    }
}
