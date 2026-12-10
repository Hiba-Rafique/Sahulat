import re
from typing import Annotated, Literal

from pydantic import BaseModel, ConfigDict, Field, StringConstraints

Control = Literal["PICKUP", "DESTINATION", "FROM", "TO", "CURRENT_FARE", "INCREASE_FARE",
                  "DECREASE_FARE", "RIDE_CARD", "PAYMENT", "AUTO_ACCEPT", "FIND_DRIVERS"]
Goal = Literal["BOOK", "CHEAPEST_RIDE", "AFFORDABLE_CAR", "AC_CAR", "UNDERSTAND", "REVIEW"]
RideId = Annotated[str, StringConstraints(pattern=r"^r[0-9a-f]{8}$")]
Money = Annotated[str, StringConstraints(pattern=r"^[0-9]{1,9}(\.[0-9]{1,2})?$")]
Currency = Literal["Rs", "PKR", "USD", "EUR", "GBP", "AED", "INR", "BDT"]
Budget = Annotated[int, Field(ge=1, le=1_000_000)]

# Unstructured addresses cannot be reliably detected. The app also requires the user
# to review the exact wording before sending any question to online assistance.
PRIVATE_QUERY = re.compile(
    r"https?://|www\.|@|(?:\d[\s()+.-]*){7,}|"
    r"\b(?:address|street|avenue|block|house\s*(?:no|number)|phone\s*(?:no|number)|cnic)\b"
    r"|(?:پتہ|موبائل نمبر|شناختی کارڈ|گلی\s*(?:نمبر|\d))",
    re.IGNORECASE,
)
BUDGET_CONTEXT = re.compile(
    r"\b(?:budget|afford|have|within|under|maximum|max|only|limit|spend|paas|pas|sirf)\b"
    r"|بجٹ|پاس|صرف|زیادہ سے زیادہ|خرچ", re.IGNORECASE,
)
RUPEES = re.compile(r"\b(?:pkr|rs|rupees?|rup[ae]y[e]?)\b|روپے|روپیہ", re.IGNORECASE)
AC_CAR = re.compile(
    r"\b(?:a/?c|air.conditioned)\s+(?:wali\s+)?(?:car|gaari|gari)\b|اے\s*سی\s*والی\s*گاڑی",
    re.IGNORECASE,
)


def query_amounts(query):
    return [int(value.replace(",", "")) for value in re.findall(
        r"(?<![\w.,])(?:\d{1,3}(?:,\d{3}){1,2}|\d{1,7})(?!\w|[.,]\d)", query
    )]


def stated_budget(query):
    amounts = query_amounts(query)
    if len(amounts) != 1 or not BUDGET_CONTEXT.search(query) or not RUPEES.search(query):
        return None
    amount = amounts[0]
    return amount if 1 <= amount <= 1_000_000 else None


class StrictModel(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)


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


class Memory(StrictModel):
    budget_pkr: Budget | None
    vehicle: Literal["ANY", "CAR", "MOTORCYCLE", "NO_MOTORCYCLE"]
    ac_required: bool
    recent_rides: Annotated[list[RideId], Field(max_length=2)]
    recent_control: Control | None
    clarification: Literal["NONE", "BUDGET", "VEHICLE", "AC", "REFERENCE"]


class Screen(StrictModel):
    screen: Literal["HOME", "ROUTE_SELECTION", "FARE_SELECTION", "RIDE_OPTIONS"]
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


class AssistRequest(StrictModel):
    request_id: Annotated[str, StringConstraints(pattern=r"^[0-9a-f-]{36}$")]
    session_id: Annotated[str, StringConstraints(pattern=r"^[0-9a-f-]{36}$")]
    screen_version: Annotated[int, Field(ge=0)]
    language: Literal["en-US", "ur-PK"]
    query: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=240)]
    context: Screen
    memory: Memory


class Decision(StrictModel):
    # The model selects the response template. The phone fills it with current facts.
    intent: Literal["GUIDE", "RECOMMEND", "COMPARE", "SAVINGS", "BUDGET", "EXPLAIN", "FARE",
                    "PAYMENT", "REVIEW", "COMFORT", "PRICE_REASON", "CHOICE", "CLARIFY", "UNAVAILABLE", "UNRELATED"]
    goal: Goal | None
    budget_pkr: Budget | None
    clear_budget: bool
    vehicle: Literal["ANY", "CAR", "MOTORCYCLE", "NO_MOTORCYCLE"] | None
    ac_required: bool | None
    target: Control | None
    rides: Annotated[list[RideId], Field(max_length=2)]
    cheaper_alternative: bool
    clarification: Literal["NONE", "BUDGET", "VEHICLE", "AC", "REFERENCE"]


def grounded(decision: Decision, request: AssistRequest) -> bool:
    context = request.context
    rides = {ride.id for ride in context.rides if ride.visible}
    digits = set(query_amounts(request.query))
    return (
        (decision.target is None or decision.target in context.controls)
        and set(decision.rides) <= rides and len(set(decision.rides)) == len(decision.rides)
        and (decision.budget_pkr is None or decision.budget_pkr in digits)
        and (decision.intent != "EXPLAIN" or decision.target is not None)
        and (decision.intent != "CLARIFY" or decision.clarification != "NONE")
        and not (decision.clear_budget and decision.budget_pkr is not None)
    )


def provider_schema():
    schema = Decision.model_json_schema()
    # Use the portable subset shared by both providers. Pydantic checks the full constraints.
    def clean(value):
        if isinstance(value, dict):
            return {key: clean(item) for key, item in value.items()
                    if key not in {"title", "pattern", "minimum", "maximum", "maxItems"}}
        return [clean(item) for item in value] if isinstance(value, list) else value
    return clean(schema)
