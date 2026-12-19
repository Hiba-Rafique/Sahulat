import re
from typing import Annotated, Literal, get_args

from pydantic import BaseModel, ConfigDict, Field, StringConstraints, field_validator

Control = Literal["PICKUP", "DESTINATION", "FROM", "TO", "CURRENT_FARE", "INCREASE_FARE",
                  "DECREASE_FARE", "RIDE_CARD", "PAYMENT", "AUTO_ACCEPT", "FIND_DRIVERS"]
Goal = Literal["BOOK", "CHEAPEST_RIDE", "AFFORDABLE_CAR", "AC_CAR", "UNDERSTAND", "REVIEW"]
RideId = Annotated[str, StringConstraints(pattern=r"^r[0-9a-f]{8}$")]
ScreenRef = Annotated[str, StringConstraints(pattern=r"^e[0-9a-f]{12}$")]
Money = Annotated[str, StringConstraints(pattern=r"^[0-9]{1,9}(\.[0-9]{1,2})?$")]
Currency = Literal["Rs", "PKR", "USD", "EUR", "GBP", "AED", "INR", "BDT"]
Budget = Annotated[int, Field(ge=1, le=1_000_000)]

# Block common private details before contacting a provider.
PRIVATE_QUERY = re.compile(
    r"https?://|www\.|@|(?:\d[\s()+.-]*){7,}|"
    r"\b(?:address|street|avenue|block|house\s*(?:no|number)|phone\s*(?:no|number)|cnic)\b"
    r"|(?:پتہ|موبائل نمبر|شناختی کارڈ|گلی\s*(?:نمبر|\d))",
    re.IGNORECASE,
)
LIVE_DETAIL = re.compile(
    r"\d|\b(?:rupees?|pkr|rs|dollars?|minutes?|kilomet(?:ers?|res?))\b"
    r"|روپ[ےیہ]|منٹ", re.IGNORECASE,
)
CONTROL_KEY = re.compile(r"\b[A-Z]+(?:_[A-Z]+)+\b")
CATEGORY_NAME = re.compile(r"\b(?:mini|moto|premium|economy|ride\s+a/?c)\b|منی سواری|پریمیم", re.IGNORECASE)
UNVERIFIED_OUTCOME = re.compile(
    r"\b(?:the app|indrive)\s+(?:will|always|usually|automatically)\b"
    r"|\b(?:ride|trip|booking)\s+(?:will|would|has)\s+(?:be|been)\s+(?:cancell?ed|confirmed|booked)\b"
    r"|(?:سواری|رائیڈ|بکنگ).{0,24}(?:منسوخ|پکی).{0,12}(?:جائے گ[ای]|ہو گ[ای])"
    r"|(?:ایپ|ان ڈرائیو).{0,40}(?:دکھائے گ[ای]|خود بخود)"
    r"|\b(?:paying|payment|cash).{0,45}\b(?:is|will be)\s+(?:(?:always|generally|usually|completely)\s+)?safe\b"
    r"|(?:منسوخ|دوبارہ|پیش\s?کش|کرای[ہے]).{0,32}(?:کرن[ای]|دین[ای])\s+(?:ہو\s?گ[یای]|پڑے گ[یای])",
    re.IGNORECASE,
)
UNSEEN_SCREEN = re.compile(
    r"\b(?:your|this|the current) screen (?:shows|has|displays|contains)\b"
    r"|(?:اسکرین|سکرین) (?:کے )?(?:اوپر|نیچے|دائیں|بائیں)"
    r"|(?:اوپر|نیچے|دائیں|بائیں).{0,24}(?:بٹن|نقشہ|خانہ).{0,16}(?:موجود|دکھ|نظر)",
    re.IGNORECASE,
)
UI_LABEL = re.compile(r"\b(?:screen|map|tab|button|menu|field|box|icon|control)\b", re.IGNORECASE)
UI_LOCATION = re.compile(
    r"\b(?:(?:at|near|along|in|on) (?:the )?(?:top|bottom|left|right)|you (?:can|will|should) see)\b",
    re.IGNORECASE,
)


def safe_explanation(text, language=None):
    letters = [char for char in (text or "") if char.isalpha()]
    urdu_letters = sum("\u0600" <= char <= "\u06ff" for char in letters)
    matches_language = (
        urdu_letters >= 3 and urdu_letters * 2 >= len(letters) if language == "ur-PK"
        else urdu_letters * 2 < len(letters) if language == "en-US" else True
    )
    if language == "en-US" and text:
        roman_urdu = re.findall(r"\b(?:wali|wala|gaari|gari|kiraya|karain|karein|hain|letay|chun|aap|agar|rupey|zyada)\b",
                               text, re.IGNORECASE)
        if len(set(map(str.lower, roman_urdu))) >= 3:
            matches_language = False
    return bool(text and text.strip() and not PRIVATE_QUERY.search(text)
                and not LIVE_DETAIL.search(text) and not CONTROL_KEY.search(text) and not CATEGORY_NAME.search(text)
                and not UNVERIFIED_OUTCOME.search(text) and matches_language)


def checked_explanation(text, language):
    if safe_explanation(text, language):
        return text
    sentences = re.split(r"(?<=[.!?۔؟])\s+", text)
    kept = [sentence for sentence in sentences if safe_explanation(sentence, language)]
    return " ".join(kept) or None

BUDGET_CONTEXT = re.compile(
    r"\b(?:budget|afford|have|within|under|maximum|max|only|limit|spend|paas|pas|sirf)\b"
    r"|بجٹ|پاس|صرف|زیادہ سے زیادہ|خرچ", re.IGNORECASE,
)
RUPEES = re.compile(r"\b(?:pkr|rs|rupees?|rup[ae]y[e]?)\b|روپے|روپیہ", re.IGNORECASE)
BUDGET_WORD = re.compile(r"\bbudget\b|بجٹ", re.IGNORECASE)
HYPOTHETICAL = re.compile(r"\b(?:if|suppose|imagine|agar)\b|اگر|فرض کریں", re.IGNORECASE)
RELATIVE_UP = re.compile(
    r"\b(?:add|increase|raise|extra|barha\w*)\b|مزید|بڑھا"
    r"|\d\s*(?:rupees?|rupaye?|روپے)?\s*(?:more\b|aur(?=\s*(?:rakh|daal|barha|[.?!]|$))"
    r"|اور(?=\s*(?:رکھ|ڈال|بڑھا|اضاف|زیادہ|[۔؟!?]|$)))",
    re.IGNORECASE,
)
RELATIVE_DOWN = re.compile(r"\b(?:lower|decrease|less|reduce|kam)\b|کم|گھٹا", re.IGNORECASE)
ABSOLUTE_BUDGET = re.compile(r"\b(?:to|at|up to|under|within)\s+\d|\d\s*(?:تک|سے کم|se kam)", re.IGNORECASE)
RIDE_LIMIT = re.compile(
    r"(?:under|within|se kam|mein|میں|سے کم).{0,28}(?:ride|car|gari|sawari|سواری|گاڑی)"
    r"|(?:ride|car|gari|sawari|سواری|گاڑی).{0,28}(?:under|within|se kam|سے کم)", re.IGNORECASE,
)
RIDE_OPTIONS = re.compile(
    r"\b(?:options?|which rides|what rides|show (?:me )?rides|sawariy+a+n?)\b|سواریاں|کون سی سواریاں|کن گاڑیوں|کون سی گاڑیاں",
    re.IGNORECASE,
)
HUNDREDS = (
    ("one", "ek", "ایک"), ("two", "do", "دو"), ("three", "teen", "تین"), ("four", "char", "chaar", "چار"),
    ("five", "panch", "paanch", "پانچ"), ("six", "chay", "chhe", "chheh", "چھ"),
    ("seven", "saat", "سات"), ("eight", "aath", "آٹھ"), ("nine", "nau", "نو"),
)
HUNDRED_VALUES = {alias: index * 100 for index, aliases in enumerate(HUNDREDS, 1) for alias in aliases}
SPOKEN_HUNDREDS = re.compile(r"(?<!\w)(" + "|".join(HUNDRED_VALUES) + r")\s+(?:hundred|sau|so|سو)(?!\w)",
                            re.IGNORECASE)
AC_CAR = re.compile(
    r"\b(?:a/?c|air.conditioned)\s+(?:wali\s+)?(?:car|gaari|gari)\b|اے\s*سی\s*والی\s*گاڑی",
    re.IGNORECASE,
)
AC_CUE = re.compile(r"\b(?:a\s*[/.-]?\s*c|air.condition\w*)\b|اے\s*سی|ایئر\s*کنڈیشن", re.IGNORECASE)
VEHICLE_CUE = re.compile(
    r"\b(?:cars?|bikes?|motorcycles?|motorbikes?|moto|gaari|gari|either|any (?:ride|vehicle))\b"
    r"|گاڑی|بائیک|موٹر\s*سائیکل|کوئی بھی سواری", re.IGNORECASE,
)
BUDGET_CLEAR = re.compile(
    r"\b(?:remove|clear|forget|ignore|no)\s+(?:(?:the|my)\s+)?(?:price |spending )?(?:budget|limit)\b"
    r"|بجٹ.{0,18}(?:ہٹا|بھول)|کوئی حد نہیں", re.IGNORECASE,
)
CONTROL_NOUN = re.compile(r"\b(?:button|control|switch|toggle|batan)\b|بٹن|سوئچ", re.IGNORECASE)
CONTROL_TOPICS = {
    "DECREASE_FARE": re.compile(r"\b(?:minus|lower fare|decrease fare|kam kiraya)\b|مائنس|کرای[ہے] کم", re.IGNORECASE),
    "INCREASE_FARE": re.compile(r"\b(?:plus|raise fare|increase fare)\b|پلس|کرای[ہے] بڑھ", re.IGNORECASE),
    "PAYMENT": re.compile(r"\b(?:payment|cash)\b|ادائیگی|کیش", re.IGNORECASE),
    "AUTO_ACCEPT": re.compile(r"\bauto[ -]?accept\b|آٹو ایکسپٹ|آٹو قبول", re.IGNORECASE),
    "FIND_DRIVERS": re.compile(r"\bfind drivers\b|ڈرائیور ڈھونڈ", re.IGNORECASE),
}


def explicit_control(query, controls):
    if not CONTROL_NOUN.search(query):
        return None
    topics = [target for target, pattern in CONTROL_TOPICS.items() if pattern.search(query)]
    return topics[0] if len(topics) == 1 and topics[0] in controls else None


def query_amounts(query):
    numeric = [int(value.replace(",", "")) for value in re.findall(
        r"(?<![\w.,])(?:\d{1,3}(?:,\d{3}){1,2}|\d{1,7})(?!\w|[.,]\d)", query
    )]
    return numeric + [HUNDRED_VALUES[item.lower()] for item in SPOKEN_HUNDREDS.findall(query)]


def stated_budget(query):
    amounts = query_amounts(query)
    if len(amounts) != 1 or not (
        BUDGET_WORD.search(query) or RIDE_LIMIT.search(query) or BUDGET_CONTEXT.search(query) and RUPEES.search(query)
    ):
        return None
    amount = amounts[0]
    return amount if 1 <= amount <= 1_000_000 else None


def relative_budget(request):
    if request.memory.journey is None or not BUDGET_WORD.search(request.query) or ABSOLUTE_BUDGET.search(request.query):
        return None
    amounts = query_amounts(request.query)
    up, down = bool(RELATIVE_UP.search(request.query)), bool(RELATIVE_DOWN.search(request.query))
    if len(amounts) != 1 or up == down:
        return None
    return amounts[0] if up else -amounts[0]


class StrictModel(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)


TurnKind = Literal["GOAL", "PREFERENCE", "QUESTION", "CHOICE", "CONTROL"]
Intent = Literal["ANSWER", "PREFERENCES", "GUIDE", "RECOMMEND", "OPTIONS", "CONTEXT_HELP", "COMPARE",
                 "SAVINGS", "BUDGET", "EXPLAIN", "FARE", "PAYMENT", "REVIEW", "COMFORT", "PRICE_REASON",
                 "WHY_RECOMMEND", "CHOICE", "CLARIFY", "UNAVAILABLE", "UNRELATED", "AC_LOOKUP"]
JourneyAction = Literal["NONE", "START", "CONTINUE", "ABANDON", "SELECT_RIDE", "REJECT_RIDE"]
DestinationKind = Literal["HOME", "WORK", "UNIVERSITY", "HOSPITAL", "OTHER"]
Preference = Literal["LOW_PRICE", "COOL", "COMFORT", "FAST_PICKUP"]


class JourneyTurn(StrictModel):
    kind: TurnKind
    intent: Intent
    screen: Literal["HOME", "ROUTE_SELECTION", "FARE_SELECTION", "RIDE_OPTIONS", "UNKNOWN"]
    rides: Annotated[list[RideId], Field(max_length=2)]
    control: Control | None


class JourneyMemory(StrictModel):
    active: bool
    destination: DestinationKind | None
    destination_confirmed: bool
    destination_observed: bool
    budget_flexible: bool
    preferences: Annotated[list[Preference], Field(max_length=4)]
    recommendation: RideId | None
    ride_choice: RideId | None
    rejected_ride: RideId | None = None
    pending: Literal["NONE", "DESTINATION", "RIDE", "REVIEW"]
    history: Annotated[list[JourneyTurn], Field(max_length=6)]


class JourneyUpdate(StrictModel):
    kind: TurnKind
    action: JourneyAction = "NONE"
    destination: DestinationKind | None = None
    confirm_destination: bool = False
    preferences: Annotated[list[Preference], Field(max_length=4)] = Field(default_factory=list)
    remove_preferences: Annotated[list[Preference], Field(max_length=4)] = Field(default_factory=list)
    budget_flexible: bool | None = None
    budget_delta: Annotated[int, Field(ge=-1_000_000, le=1_000_000)] | None = None
    hypothetical: bool = False


class Fare(StrictModel):
    amount: Money
    currency: Currency
    kind: Literal["CURRENT", "ESTIMATED", "DISPLAYED"]


class Ride(StrictModel):
    id: RideId
    vehicle: Literal["CAR", "MOTORCYCLE", "UNKNOWN"]
    ac: Literal["YES", "NO", "UNKNOWN"]
    fare: Fare | None
    visible: bool
    selected: bool
    category: Literal["MOTO", "MINI", "RIDE_AC", "PREMIUM", "COMFORT", "ECONOMY", "RIDE"] | None = None
    passengers: Annotated[int, Field(ge=1, le=12)] | None = None
    eta_minutes: Annotated[int, Field(ge=0, le=180)] | None = None


class ConversationTurn(StrictModel):
    question: Annotated[str, StringConstraints(min_length=1, max_length=240)]
    answer: Annotated[str, StringConstraints(min_length=1, max_length=480)]


class Memory(StrictModel):
    budget_pkr: Budget | None
    vehicle: Literal["ANY", "CAR", "MOTORCYCLE", "NO_MOTORCYCLE"]
    ac_required: bool
    recent_rides: Annotated[list[RideId], Field(max_length=2)]
    recent_control: Control | None
    clarification: Literal["NONE", "BUDGET", "VEHICLE", "AC", "REFERENCE"]
    previous_answer: Annotated[str, StringConstraints(max_length=480)] | None = None
    journey: JourneyMemory | None = None
    turns: Annotated[list[ConversationTurn], Field(max_length=4)] | None = None


ScreenTopic = Literal["BACK", "CLOSE", "CONTINUE", "DONE", "SEARCH", "SETTINGS", "SUPPORT", "LANGUAGE",
                      "APPEARANCE", "LIGHT_THEME", "DARK_THEME", "SYSTEM_THEME", "PAYMENT", "DISPLAYED_FARE", "RECEIPT",
                      "NOTIFICATIONS", "PICKUP", "DESTINATION", "MENU", "CANCEL", "CONTACT", "SHARE",
                      "OFFERS", "SEARCHING", "ASSIGNED", "APPROACHING", "ARRIVED", "ACTIVE", "CANCELLED",
                      "COMPLETED", "NO_RESULTS"]


class ScreenItem(StrictModel):
    id: ScreenRef
    topic: ScreenTopic
    role: Literal["HEADING", "TEXT", "BUTTON", "FIELD", "TOGGLE"]
    enabled: bool
    selected: bool
    pointable: bool
    group: Annotated[int, Field(ge=1, le=512)] | None = None
    pickup_minutes: Annotated[int, Field(ge=1, le=180)] | None = None
    fare_pkr: Annotated[int, Field(ge=0, le=999999)] | None = None

    @field_validator("pickup_minutes")
    @classmethod
    def pickup_value_only(cls, value, info):
        if value is not None and info.data.get("topic") != "PICKUP":
            raise ValueError("Unexpected displayed value")
        return value

    @field_validator("fare_pkr")
    @classmethod
    def fare_value_only(cls, value, info):
        if value is not None and info.data.get("topic") != "DISPLAYED_FARE":
            raise ValueError("Unexpected displayed fare")
        return value


class Screen(StrictModel):
    screen: Literal["HOME", "ROUTE_SELECTION", "FARE_SELECTION", "RIDE_OPTIONS", "UNKNOWN"]
    phase: Literal["WAITING", "SET_ROUTE", "CHECK_PICKUP", "ENTER_DESTINATION",
                   "COMPARE_RIDES", "REVIEW_RIDE", "EXPLAIN_SCREEN"]
    goal: Goal
    mode: Literal["TEACH", "ASSIST"]
    controls: Annotated[list[Control], Field(max_length=11)]
    focused: Control | None
    rides: Annotated[list[Ride], Field(max_length=12)]
    current_fare: Fare | None
    payment: Literal["CASH", "CARD", "DIGITAL"] | None
    auto_accept: bool | None
    screen_items: Annotated[list[ScreenItem], Field(min_length=1, max_length=16)] | None = None
    screen_age_ms: Annotated[int, Field(ge=0, le=3000)] | None = None


class AssistRequest(StrictModel):
    request_id: Annotated[str, StringConstraints(pattern=r"^[0-9a-f-]{36}$")]
    session_id: Annotated[str, StringConstraints(pattern=r"^[0-9a-f-]{36}$")]
    screen_version: Annotated[int, Field(ge=0)]
    language: Literal["en-US", "ur-PK"]
    query: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=240)]
    context: Screen
    memory: Memory


class Decision(StrictModel):
    intent: Intent = "ANSWER"
    goal: Goal | None = None
    budget_pkr: Budget | None = None
    clear_budget: bool = False
    vehicle: Literal["ANY", "CAR", "MOTORCYCLE", "NO_MOTORCYCLE"] | None = None
    ac_required: bool | None = None
    target: Control | None = None
    rides: Annotated[list[RideId], Field(max_length=12)] = Field(default_factory=list)
    cheaper_alternative: bool = False
    clarification: Literal["NONE", "BUDGET", "VEHICLE", "AC", "REFERENCE"] = "NONE"
    answer: Annotated[str, StringConstraints(strip_whitespace=True, max_length=480)] | None = None
    pause_guidance: bool = False
    consider_without_ac: bool = False
    journey: JourneyUpdate | None = None
    screen_ref: ScreenRef | None = None

    @field_validator("target", mode="before")
    @classmethod
    def optional_target(cls, value):
        return value if value in get_args(Control) else None

    @field_validator("screen_ref", mode="before")
    @classmethod
    def optional_screen_ref(cls, value):
        return value if isinstance(value, str) and re.fullmatch(r"e[0-9a-f]{12}", value) else None

    @field_validator("rides", mode="before")
    @classmethod
    def optional_rides(cls, value):
        if not isinstance(value, list):
            return []
        return [ride for ride in value if isinstance(ride, str) and re.fullmatch(r"r[0-9a-f]{8}", ride)][:12]


def grounded(decision: Decision, request: AssistRequest) -> bool:
    context = request.context
    if context.screen_items or context.screen == "UNKNOWN":
        return (decision.intent in {"ANSWER", "CONTEXT_HELP"} and decision.answer is not None
                and decision.target is None and not decision.rides and decision.journey is None
                and general_target_valid(decision.screen_ref, context.screen_items or []))
    if decision.screen_ref is not None:
        return False
    rides = {ride.id for ride in context.rides}
    digits = set(query_amounts(request.query))
    journey = decision.journey
    contextual_preference = bool(journey and (journey.preferences or journey.remove_preferences
                                             or journey.budget_delta is not None or journey.confirm_destination))
    return (
        (decision.target is None or decision.target in context.controls)
        and set(decision.rides) <= rides and len(set(decision.rides)) == len(decision.rides)
        and (decision.budget_pkr is None or decision.budget_pkr in digits)
        and (decision.intent != "EXPLAIN" or decision.target is not None or decision.answer is not None)
        and (decision.intent != "ANSWER" or decision.answer is not None)
        and (decision.intent != "PREFERENCES" or decision.answer is not None or decision.budget_pkr is not None
             or decision.clear_budget or decision.vehicle is not None or decision.ac_required is not None
             or contextual_preference)
        and (decision.intent != "CLARIFY" or decision.clarification != "NONE")
        and not (decision.clear_budget and decision.budget_pkr is not None)
    )


def validate_decision(decision: Decision, request: AssistRequest):
    context = request.context
    if context.screen_items or context.screen == "UNKNOWN":
        answer = checked_explanation(decision.answer, request.language) if decision.answer else None
        if not context.screen_items and answer and (
            UNSEEN_SCREEN.search(answer) or UI_LABEL.search(answer) and UI_LOCATION.search(answer)
        ):
            return Decision(), ["unobserved_screen_claim"]
        return Decision(
            answer=answer,
            screen_ref=decision.screen_ref if general_target_valid(decision.screen_ref, context.screen_items or []) else None,
        ), []
    spoken_delta = relative_budget(request)
    budget = stated_budget(request.query) if spoken_delta is None else None
    ride_ids = {ride.id for ride in context.rides}
    changes = {}
    journey = decision.journey
    hypothetical = request.memory.journey is not None and HYPOTHETICAL.search(request.query) is not None
    if spoken_delta is not None and decision.intent in {
        "ANSWER", "PREFERENCES", "BUDGET", "CLARIFY", "OPTIONS", "RECOMMEND", "EXPLAIN", "SAVINGS",
    }:
        journey = (journey or JourneyUpdate(kind="QUESTION" if hypothetical else "PREFERENCE")).model_copy(
            update={"budget_delta": spoken_delta, "hypothetical": hypothetical or bool(journey and journey.hypothetical)}
        )
        changes.update(intent="RECOMMEND", clarification="NONE", target=None)
    elif hypothetical:
        journey = (journey or JourneyUpdate(kind="QUESTION")).model_copy(update={"hypothetical": True})
    delta = journey.budget_delta if journey is not None else None
    if journey is not None:
        if journey.hypothetical:
            changes.update(goal=None, pause_guidance=False)
        elif journey.kind == "GOAL" and journey.action == "NONE" and (
            journey.destination is not None or decision.goal is not None and decision.intent in {"GUIDE", "RECOMMEND"}
        ):
            journey = journey.model_copy(update={"action": "START"})
        if delta is not None and (not delta or abs(delta) not in query_amounts(request.query)
                                  or request.memory.budget_pkr is None
                                  or not 1 <= request.memory.budget_pkr + delta <= 1_000_000):
            journey = journey.model_copy(update={"budget_delta": None})
            changes.update(intent="CLARIFY", clarification="BUDGET", answer=None)
        if delta is not None:
            changes.update(budget_pkr=None, clear_budget=False)
        if journey.action in {"SELECT_RIDE", "REJECT_RIDE"}:
            if journey.hypothetical:
                journey = journey.model_copy(update={"action": "NONE"})
            elif len(decision.rides) > 1 or any(ride not in ride_ids for ride in decision.rides):
                journey = journey.model_copy(update={"action": "NONE"})
                changes.update(intent="CLARIFY", clarification="REFERENCE", answer=None)
            else:
                changes["intent"] = "CHOICE"
        elif not journey.hypothetical and (
            journey.action in {"CONTINUE", "ABANDON"} or journey.action == "START" and
            context.screen in {"HOME", "ROUTE_SELECTION"}
        ):
            changes.update(intent="GUIDE", clarification="NONE")
        changes["journey"] = journey
    if decision.answer is not None:
        answer = None if decision.intent in {"GUIDE", "FARE", "SAVINGS", "BUDGET", "PAYMENT"} else (
            checked_explanation(decision.answer, request.language)
        )
        if answer != decision.answer and "answer" not in changes:
            changes["answer"] = answer
    available_rides = list(dict.fromkeys(ride for ride in decision.rides if ride in ride_ids))
    if available_rides != decision.rides:
        changes["rides"] = available_rides
    if decision.target is not None and (decision.target not in context.controls or decision.intent == "ANSWER"):
        changes["target"] = None
    mentioned_control = explicit_control(request.query, context.controls)
    if mentioned_control is not None and decision.intent in {"ANSWER", "EXPLAIN", "GUIDE"}:
        changes.update(intent="EXPLAIN", clarification="NONE", target=mentioned_control)
    if decision.budget_pkr is not None and decision.budget_pkr not in query_amounts(request.query):
        changes["budget_pkr"] = None
    if decision.vehicle is not None and not (
        VEHICLE_CUE.search(request.query) or decision.vehicle == "CAR" and AC_CUE.search(request.query)
    ):
        changes["vehicle"] = None
    if decision.ac_required is not None and not AC_CUE.search(request.query):
        changes["ac_required"] = None
    if decision.clear_budget and not BUDGET_CLEAR.search(request.query):
        changes["clear_budget"] = False
    if budget is not None and delta is None and decision.intent in {
        "PREFERENCES", "RECOMMEND", "OPTIONS", "BUDGET", "GUIDE", "CLARIFY", "CONTEXT_HELP",
    }:
        if decision.budget_pkr != budget or decision.clear_budget:
            changes.update(budget_pkr=budget, clear_budget=False)
        if not decision.answer and RIDE_OPTIONS.search(request.query) and decision.intent != "OPTIONS":
            changes.update(intent="OPTIONS", clarification="NONE")
    if changes.get("intent", decision.intent) == "EXPLAIN" and changes.get("target", decision.target) is None:
        target = next((value for value in (context.focused, request.memory.recent_control)
                       if value is not None and value in context.controls), None)
        if changes.get("answer", decision.answer) is not None:
            changes.update(intent="ANSWER", clarification="NONE")
        elif decision.answer is not None and available_rides:
            changes.update(intent="PRICE_REASON", clarification="NONE")
        elif target is not None:
            changes["target"] = target
        else:
            changes.update(intent="CONTEXT_HELP", clarification="NONE")
    if journey is not None and decision.goal == "AC_CAR" and changes.get("ac_required", decision.ac_required) is not True:
        changes["goal"] = "BOOK"
    if (journey and journey.kind == "PREFERENCE" and not journey.hypothetical and journey.preferences
            and context.screen in {"FARE_SELECTION", "RIDE_OPTIONS"} and decision.intent in {"COMFORT", "PREFERENCES"}):
        changes.update(intent="RECOMMEND", rides=[], target=None)
    if changes.get("intent", decision.intent) == "CLARIFY" and changes.get("clarification", decision.clarification) == "NONE":
        changes["intent"] = "ANSWER" if changes.get("answer", decision.answer) else "CONTEXT_HELP"
    if changes.get("intent", decision.intent) in {"UNAVAILABLE", "UNRELATED"} and changes.get("answer", decision.answer):
        changes.update(intent="ANSWER", rides=[], target=None, journey=None)
    return decision.model_copy(update=changes), sorted(changes)


def general_target_valid(reference, items):
    if reference is None:
        return True
    matches = [item for item in items if item.id == reference]
    return (len(matches) == 1 and matches[0].enabled and matches[0].pointable
            and matches[0].role in {"BUTTON", "FIELD", "TOGGLE"}
            and matches[0].topic not in {"CANCEL", "CONTACT", "SHARE", "PAYMENT"}
            and sum(item.topic == matches[0].topic and item.role == matches[0].role for item in items) == 1)


def provider_schema(contextual=False, general=False):
    schema = Decision.model_json_schema()
    answer = schema["properties"].pop("answer")
    if general:
        schema["properties"] = {"answer": answer, "screen_ref": schema["properties"]["screen_ref"]}
        schema.pop("$defs", None)
    else:
        schema["properties"].pop("screen_ref")
    if not contextual:
        schema["properties"].pop("journey", None)
        schema.get("$defs", {}).pop("JourneyUpdate", None)
    # Use the portable subset shared by both providers. Pydantic checks the full constraints.
    def clean(value):
        if isinstance(value, dict):
            result = {key: clean(item) for key, item in value.items()
                      if key not in {"title", "pattern", "minimum", "maximum", "maxItems", "maxLength", "default"}}
            if "properties" in result:
                result["required"] = list(result["properties"])
            if result.get("$defs") == {}:
                del result["$defs"]
            return result
        return [clean(item) for item in value] if isinstance(value, list) else value
    if general:
        return clean(schema)
    definitions = schema.pop("$defs", None)
    envelope = {"type": "object", "additionalProperties": False, "properties": {
        "answer": answer,
        "guidance": {"anyOf": [schema, {"type": "null"}]},
    }}
    if definitions:
        envelope["$defs"] = definitions
    return clean(envelope)
