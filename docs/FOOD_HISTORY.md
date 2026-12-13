# Food history (local table)

The app keeps a local table of the meals the reservation menu has shown, for later statistics.

## What is saved, and for whom

Only **one student** is tracked: the *custom history ID* if one is set (**Food History → the
"Food history ID" card at the bottom of the screen**), otherwise the student whose login is
remembered on the device. Data of anyone else who is logged in is ignored. With no remembered
login and no custom ID, nothing is saved.

Saving happens when the reservation menu has loaded a week (after the "خلاصه رزروهای هفته"
summary arrives), and after a purchase on Buy Food.

Days with **no reservation** are never saved as meals: the site's week summary sends the literal
"رزرو نشده" placeholder as the diet name of an unreserved day, and it is filtered out at parse
time (`NewReservationJson.parseSummary`), in the snapshot builder, and in the store.

## Storage (`data/history/`)

Plain SQLite, `food_history.db`, no extra dependency. Schema version **2**.

| Table | Key | Columns |
|---|---|---|
| `history_users` | `user_id` | `name`, `credit`, `updated_at` |
| `history_foods` | `user_id, meal_key, date` | `meal_id`, `meal_name`, `day_name`, `food_id`, `food_name`, `self_name`, `price_rial`, `state`, `header_class`, `received`, `on_sale`, `from_buy_food`, `first_seen_at`, `seen_at` |

* `date` is Jalali `1405-09-21` (zero padded, so it sorts chronologically as text).
* `state` is one of `RECEIVED`, `NOT_RECEIVED`, `RESERVED`, `ON_SALE`; `header_class`, `received`
  and `on_sale` keep the raw signals it came from.
* The newest sighting of a (student, meal, date) replaces the older row; `first_seen_at` is kept.
* Nothing is pruned. The only automatic delete is a **future** reservation that was cancelled.
  Past days stay until the user clears the history.
* `from_buy_food = 1` marks a food that so far only came from the Buy Food page. It is set to 0
  (the row is replaced) the first time the reservation menu shows that date reserved.
* **v1 → v2 migration:** rows whose `food_name` is the "رزرو نشده" placeholder (saved by mistake
  as reserved meals, inflating the meal count) are deleted on upgrade.

## Not slowing the app down

Every write goes through one dedicated thread at `THREAD_PRIORITY_BACKGROUND`, one transaction per
snapshot. The screens only build a small snapshot and hand it over. The history screen reads on the
IO pool (WAL mode, so reads never wait for a write).

## Changing the schema

Raise `VERSION` in `FoodHistoryDb` and add the migration to `onUpgrade`. Never drop `history_foods`.