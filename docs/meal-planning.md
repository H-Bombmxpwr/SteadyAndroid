# Meal planning & prep

Steady can help with three related questions: what you could eat, what to buy or cook, and what you already have ready. It lives under the **Food** menu on Day Plan; food logging works independently.

The Android port currently supports the manual planning path. AI plan generation, live recipe feeds, nearby restaurant discovery and grocery-price entry are not complete.

## Planning meals

Open **Day Plan → Food** to choose recipes and plan meals. Pick the recipe, date, meal and portions. The distinction matters: **planning is not eating**. Nothing enters your calorie or protein totals until you log the meal.

Use the recipe library and bundled Discover catalog as starting points. Review ingredients and your recorded allergies; ingredient-name checks cannot establish whether a meal is safe for an allergy or cross-contact concern.

## Prep and leftovers

Prep is derived from your planned meals. Record cooking and the actual yield to create prepared-food inventory. Keeping track of leftovers does not change the day's intake.

The planning engine handles portions, cooking splits and storage reminders. Use the prep view to review what is ready and what still needs cooking.

## Logging a planned meal

**Log meal** creates ordinary food entries and takes the portion out of the batch. The logging bridge guards against counting the same planned meal twice. Undoing the log restores the portion and removes the intake. Marking a portion as eaten by someone else affects inventory without adding it to your nutrition.

## Groceries

The grocery list combines remaining recipe needs, accounts for stock and purchases, and retains purchase history when plans change. Configure preferred stores under **Settings → Food preferences**.

A Groceries home-screen widget is available. Check items in the app; checking them directly in the widget is not implemented. The iPhone Lock Screen shopping list, automatic store discovery and complete aisle/price controls are not available in this build.

## Recipes

Saved meals and full recipes live in the library. The bundled Discover catalog includes recipe source links; it is not a live recipe feed. Manual recipes and planning work without an AI key.

Open a recipe to see its ingredients and amounts. They follow **Recipes and groceries** under [Units](getting-started.md#units), and so does the grocery list. Changing it changes every recipe you've saved. A recipe imported before Steady kept the recipe's own amounts shows them worked out from each ingredient's weight; import the same link again and save it to get the original ones.

{.next}
Next: [AI features →](ai-features.md)
