# Sahulat inDrive flow inventory

## Scope

This inventory describes inDrive 5.197.0 on the Android 11 test phone. Controls and services can differ by region, account, and inDrive release. The survey stops before submitting any ride, courier, freight, ticket, or rental request. It also leaves account settings, payments, messages, calls, safety actions, and ratings untouched.

For each implemented flow, retain the user’s goal across screens, show one useful next step, highlight a unique control exposed by accessibility, and keep speech and the highlight in sync. Ask a short clarifying question when a choice matters. If a control or its value is unavailable, name the limitation and offer the next verified action. Keep private trip and contact details on the phone.

## Passenger inventory

| Area | Observed screens and controls | Flows to specify |
| --- | --- | --- |
| City rides home | Main menu, service tiles, destination control, popular or recent places, map location control | Start a city ride, distinguish a different service, explain what each entry opens |
| Route search | From and To, Suggested and Saved tabs, search results, clear search, Choose on map, Close | Search or change pickup and destination, choose a saved place, distinguish similar results, explain missing pickup or destination |
| Map picker | Map pin, current-location arrow, Back, Done | Position a pin, check when Done is available, return to search when the map is unhelpful |
| Fare preview | Route summary, category cards, selected-category information, current fare, plus and minus, Auto-accept, Payment, Options, Find drivers | Compare visible rides, explain unknown AC or fare, retain price and vehicle preferences, explain adjustments and Auto-accept, review before submission |
| Fare sheets | Payment list showed Cash, Easypaisa and JazzCash. Options showed Comments and More than 4 passengers. A selected-category details sheet opened with limited accessibility | Guide to payment and ride options, distinguish selected from merely available, explain category details only when exposed |
| Order history | All and City rides filters, trip rows, Back. Trip detail showed route, status, duration, distance, rating, Receipt, Support, repeat ride and return route | Find a previous trip, clarify which ride, help with lost items and fare concerns, locate receipts, explain repeat and return without starting them |
| Support | Support chat opened from a past trip. The visible chat exposed no usable accessibility controls on the phone | Help the user reach Support and suggest what to write. Leave all entry and sending to the user |
| Saved places | Drawer entry and Saved tab in route search | Locate existing saved places, distinguish choosing one from managing it, explain add or edit only where verified |
| Profile | Drawer profile header, profile dashboard, account entry and logout | Locate the profile, explain available sections. Leave all account changes to the user |
| Settings | Appearance, distance units, language, location sharing, legal documents, application version and account deletion | Find and explain language, appearance, distance units and location sharing. Guide the user to inspect a setting and leave its value unchanged |
| Appearance | Opened from Settings. Light and Dark were visible in the choice list | Explain how to find the theme choices and wait for the user to choose |
| Safety | Support, emergency contacts, an emergency-call control, and tips on proactive support, driver verification, privacy, ride safety and accidents. Opened one educational tip and observed a separate content page | Find Safety and its educational cards. Keep emergency, call, share and contact controls user-operated |
| Notifications | Drawer entry opened a screen with an empty-state illustration and text. No populated alert was available | Explain the empty screen, then add reading and routing for populated alerts once observed |
| City to City | A permission prompt could be dismissed. The entry showed a city selector, map location, route search, order type cards including Send a parcel, and a My orders tab. The route sheet exposed separate editable departure and destination fields | Explain intercity versus city rides, guide to route search, distinguish passenger trips from sending a parcel, inspect listings and own orders without accepting anything |
| Couriers | Separate map and pickup pin, Back, location control and form fields | Guide parcel pickup and drop-off, clarify delivery versus passenger travel, explain delivery choices to the point of review |
| Freight | Independent order form with departure, destination, scheduling chips, cargo description, vehicle type, side options, photo attachments and a submit control | Ask what needs moving and when, guide the freight form with its own terms, stop before submitting the request |
| Car rental and Buses | Separate tiles on City rides Home. Rental showed Rent a Car and Airport Shuttle tabs, city, pickup date and time, rental days, With driver and Search. Buses opened a web form with a Support entry | Verify the partner pages’ accessible search and review controls before adding guidance. Keep any ticket purchase, rental confirmation or partner checkout outside the demo |
| Driver search and active trips | Unreached because they require an actual ride request | Waiting and failure states, compare fresh offers, driver assignment, pickup, trip progress, sharing or contacting, cancellation, completion and feedback |

## Demo plan

1. Start at City rides Home with “I want a cheap car and I only have cash.” Keep the car and fare goal through route entry, remember cash for review, and stop before Find drivers.
2. Ask for help with something left in a previous ride. Clarify if necessary, follow Order history and the chosen trip to Support, then ask what to write. Keep the message inside Sahulat.
3. Ask “How does inDrive verify drivers?” to demonstrate Safety navigation. Return to Home and ask “Where can I turn on dark mode?” to demonstrate finding a setting without making changes.

## Implementation progress

| Flow | Initial implementation | Verification |
| --- | --- | --- |
| Cheap car with cash | Recognize both parts of one request. Keep car-only fare guidance and remember cash for the pre-booking review | Live request highlighted the destination box and continued speaking at pickup on the route screen. Fare comparison and review have fixture coverage |
| Driver-verification tips | Guide from Home through the menu to Safety. Match the Drivers verification card by its label within the educational cards. If it is hidden, describe where to look | Live verified from Home to the Drivers verification card, including highlights and local speech. Fixture coverage excludes emergency-call controls |
| Everyday settings | Guide to appearance, distance units, app language or location sharing. Point to the relevant settings row and explain its purpose | “Where can I turn on dark mode?” live verified through the Appearance highlight and local speech. The survey opened the choice list without changing the theme |
| City route repair and saved places | A request to fix pickup or destination points to the relevant field, or the verified Back control when fare preview is open. Saved uses the route tab. When the user reaches Fare again, the temporary route goal ends and the original ride goal remains | Live “I put the wrong pickup point” highlighted From and started speech. “Use a saved address” highlighted Saved and spoke the next step after the tab opened. Fixtures cover similar results and returning to Fare |
| City to City | Navigate from Home to City to City, then point to route search or Send a parcel based on the request. Passenger guidance continues inside the route sheet | Live on the route sheet, “I need a ride to another city” highlighted the departure city and started speech. Fixtures verify the two city fields are distinct from city-ride pickup and destination |
| Couriers | Navigate from Home through the menu and point to the delivery address when its label is exposed | Live “I want to send a package” highlighted the menu, Couriers and the delivery address field. Fixtures verify the form exposes no city-ride fare or submission target in Sahulat |
| Freight | Navigate to the freight form and point to collection, delivery, cargo description and vehicle fields based on the question | Live “Where are the cargo details?” highlighted the cargo description and started speech. Fixtures verify the form exposes no request submission target in Sahulat |
| General screen help | Describe observed headings, text, options and control states on unfamiliar screens. Keep labels and live bounds on the phone. With consent, send a bounded set of canonical topics, types, states and temporary IDs for reasoning | Live inDrive Appearance answered from the visible labels. The Buses partner page resolved and highlighted Support without opening it. The deployed backend answered an unknown-screen question without inventing its layout |
| Driver-offer comparison | Retain user requirements, compare fresh eligible offers by price, pickup and rating, report known differences, and reject stale or duplicated live anchors | Synthetic fixtures only. No mapping from live inDrive driver cards is enabled without real accessibility evidence |
| Clarification follow-ups | Keep the expected answer with the active conversation through screen changes. Use the reply to continue the original task and verify visible controls or ride options again before pointing to them | Live on Android, “I want a ride for my mother” followed by “a car” highlighted the destination. Opening it continued guidance on Route. Android unit tests also cover budget, vehicle, AC, destination, lost items, and live-reference validation |

The lost-item flow is already live-verified from Home into a past trip’s Support chat. Keep it as the second demo scenario. Receipt and fare-problem guidance share that route, with fixture coverage for target selection.

## Essential passenger coverage

| Stage | Evidence and limits |
| --- | --- |
| Home, pickup and destination | On Android 11, a typed travel goal switched from the prior history task to Home → Pickup → Destination → Fare with continuous highlights and English local speech. The route used two public landmarks. Route correction and saved-destination guidance have separate live checks above. |
| Extra stops | The plus beside the destination opened a single To field. Choosing a public result returned to Fare with a two-stop summary. Sahulat explains where to look for the plus and can point to the exposed destination field. The plus itself has no accessibility label or resource ID, so Sahulat leaves it unhighlighted. |
| Fare and review | Android 11 read the visible Mini, Moto and Ride A/C offers in response to one all-options question. The review read the actual route, selected Mini fare, Cash and Auto-accept state, and explained Options. It highlighted the verified Find drivers control without activating it. Fixtures cover all-options queries with active filters and withholding the request highlight when strict requirements are unverified or contradicted. |
| Order history and trip details | Android 11 recognized Order history and the transition to an individual trip. The app exposed All, City rides, status, Receipt, Support, Repeat ride and Return route. Sahulat resolved the live City rides filter, answered “Was this ride completed?” from the visible status, and visually highlighted Receipt on the follow-up. Android TTS reported completion for the status reply and startup for the receipt reply. Fixtures cover ambiguous controls, context across history and details, and repeat and return explanations. |
| Driver search and selection | A live Android 11 request showed Searching further, Keep searching, Offering your fare, and Choose a driver. The offer card showed fare, pickup estimate, rating, ride count, car model, Accept and Decline. Offers changed or expired during inspection. The cancellation reason sheet exposed Skip and inDrive confirmed Request cancelled. The request was cancelled before selecting a driver. |
| Driver offer assistance | The user recording showed multiple simultaneous offers, including two with the same pickup estimate and different fares. The reader requires Choose a driver and associates fare and ETA with one Accept/Decline pair in the same accessibility subtree. When pickup estimates tie, equally suitable offers favor the lower comparable fare. The live hierarchy dump timed out while the cards were changing. Extraction and target placement still need a live accessibility check. |
| Pickup after selection | The recording showed a Driver is arriving in header with an approximate ETA and the car immediately below. Scrolling down exposed the agreed fare under Payment. Local help reads these facts when exposed in the current accessibility snapshot and omits missing or conflicting values. The recording verifies the visual layout. The parser is fixture tested. |
| Cancellation after selection | The recording showed Cancel the ride, a reason sheet and the final cancellation toast. Sahulat explains the reason sheet and mentions Skip only when visible. No cancellation control is operated by Sahulat. |

In the follow-up live request, an offer appeared while Sahulat was answering a search-status question and disappeared during the driver-selection question. The app attempted online help with an empty snapshot. Sahulat now clears the pre-request answer when it detects an active search and gives a local status or a brief refresh message during short gaps in the live tree. This request ended at the cancellation confirmation and returned to fare preview before any driver was selected.

During active guidance, Sahulat now speaks brief local updates for payment, driver search, visible offers, pickup and recognized ride stages. Offer announcements use one replaceable pending message. A recommendation stays tied to a fresh visible card, and the update is dropped when its facts disappear. Direct questions and speech controls take priority. Android 11 verified that one Guide Me action continued through route and fare, and opening the payment chooser triggered one completed local English announcement. The recording established the search, offer and pickup visuals. Automatic speech on those screens and recognition of active and completed rides are covered by fixtures and still need live-trip testing.

## Remaining work in pairs

The essential passenger milestone takes priority over this broader queue. Secondary service expansion and saved-place management are deferred. Passenger access to saved destinations in route search remains in scope.

This queue counts sixteen flow groups. It includes unfinished parts of existing flows and screens that still need live evidence. Pair 1 is implemented and installed, with fourteen groups waiting. The phone verified Freight timing and review and the Courier pickup explanation. The Courier pickup highlight and enabled details control still need live verification.

| Pair | First flow | Second flow |
| --- | --- | --- |
| 1 | **Couriers.** Guide pickup, drop-off, and opening parcel details. Give a checklist before the user sends anything. The phone spoke the pickup instructions when the row did not resolve, so Sahulat omitted the highlight. Fixtures cover the details control | **Freight.** Guide pickup timing, cargo and vehicle details. The phone highlighted Schedule delivery and spoke the review checklist without highlighting Create request |
| 2 | **Ride history and trip records.** Choose the relevant trip, explain its status, find a receipt, and explain repeat or return routes | **Saved-place management.** Find existing places and explain verified add and edit controls |
| 3 | **Map picker and ambiguous search results.** Explain pin placement, compare results, and return to search | **Fare and options review.** Cover remaining category details, payment and fare adjustments, and confirm the visible pre-booking summary |
| 4 | **City to City parcel.** Guide the parcel form and review | **City to City listings and My orders.** Explain available trips, order status, and next steps |
| 5 | **Notifications.** Read a populated alert and explain where it leads | **Profile, settings and Safety.** Cover remaining read-only account and safety screens and explain their controls |
| 6 | **Buses.** Guide supported search and ticket review on the partner page | **Car rental.** Guide supported search and rental review on the partner page |
| 7 | **Driver search and offer comparison.** Read search status and compare fresh visible offers on the device | **Assignment and pickup.** Explain driver assignment, approach, and arrival |
| 8 | **Active ride and cancellation.** Explain trip progress and contact, sharing and cancellation controls | **Trip completion.** Explain payment, completion, receipt and feedback |

Live acceptance for populated alerts, partner screens, and post-request stages depends on those screens being available. Use sanitized evidence from a trip the user already intends to take. Keep submission, payments, messaging and account changes with the user.

## Exploration limits

The survey and user recording provide visual evidence for driver search, offer cards, assignment, pickup and cancellation. Live accessibility details for driver cards and pickup, plus active trips and completion, still need evidence. The test demo can end at fare review or a read-only help screen.

## Capturing real trip layouts

Use the development script only during a genuine trip that you intended to take. Set up authorized USB or wireless debugging beforehand. Wireless debugging allows individual captures without a USB cable. Run one command while the desired inDrive screen is visible, changing the stage to match what you actually see.

    powershell -NoProfile -ExecutionPolicy Bypass -File .\capture-indrive-structure.ps1 -Stage offers

Other stage names are `searching`, `offer-details`, `assigned`, `approaching`, `arrival`, `active`, `cancellation`, `complete`, `payment`, `feedback` and `other`. Capture only stages that occur naturally. The command prints the path of the sanitized JSON under `%TEMP%\Sahulat-structure`. It removes the temporary device XML and leaves screenshots, raw text, real fares, addresses, contact details and coordinates out of the exported file. Review the export before sharing it.

General online help adds optional `context.screen_items` to the existing assistance request. The deployed backend accepts this extension for model reasoning and temporary references. Existing clients can continue to use the same endpoint.

## Acceptance checks

- A direct or ambiguous request gets an actionable next step or one focused clarification.
- “Show me where” or “What’s the first step?” continues the current goal without requiring the original wording again.
- A missing, disabled, off-screen, or ambiguous control does not receive a highlight.
- Returning from a sheet or the drawer preserves the ride goal. Unrelated services do not inherit city-ride fares or assumptions.
- Verification distinguishes live navigation, fixture tests, incomplete accessibility, and screens that require a real request.
