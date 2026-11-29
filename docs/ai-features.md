---
title: AI features
summary: Enable Gemini meal estimates on Android with your own key, and understand what gets sent.
---

# AI features

{.lede}
Describe a meal, photograph a plate, or paste a recipe link. Gemini breaks the meal into editable items with nutrition and portion assumptions.

## Set up your key

AI is optional. This Android build does **not** bundle a shared API key.

1. Open **Settings → AI & estimates**, or the AI setup step during onboarding.
2. Follow the link to [Google AI Studio](https://aistudio.google.com/apikey) and create an API key.
3. Copy the key into Steady and tap **Save & test**.

The key is encrypted on your phone with Android Keystore protection and is excluded from backups. You can replace or remove it in Settings. Availability, quotas and any charges follow your Google account's API terms; do not assume unlimited free usage.

An owner can build the app with an optional AI proxy URL. In that case requests without a user key use that service; a user-supplied key takes precedence. The normal build is bring-your-own-key only.

## Describe your meal

Type something like “two eggs, sourdough toast with butter, and a flat white.” Your Android keyboard can provide dictation. The result contains separate foods, amounts and nutrition, so you can review what the model assumed before logging it.

## Photo of food

Take or choose a food photo and add any context the image cannot show, such as ingredients or portion size. The image is resized before being sent for an estimate. This is a food-photo flow; your protected progress gallery is not attached to requests.

## Recipe from a link

Paste a recipe URL. The model attempts to read the recipe and return ingredients and servings. Supported video links can also supply context, but a link is not a guarantee that ingredients are available. If it fails, paste the ingredient list into Describe instead.

Review the servings and portion before logging. A recipe's total nutrition and the portion you ate are different quantities.

## Looked up or best guess

Where supported, estimates use Google Search grounding to check published nutrition. **Looked up** indicates a grounded response; **Best guess** indicates an estimate. Neither removes the need to check amounts and ingredients.

## What leaves the phone

An estimate sends the meal description, selected food image, notes or recipe link needed for that request. With your own key it goes directly to Google; an owner-configured proxy receives requests routed through it. See [Your data & privacy](your-data.md).

The shipped user flows documented here are Describe, Photo and Recipe. Broader coaching, AI meal-plan generation, restaurant suggestions and grocery-price estimation are not yet complete Android features. Do not assume every AI tool from the iPhone app is available.

## Without AI

Manual entries, saved foods, recipes, workouts and the adaptive budget still work. Food database searches and barcode lookups use Open Food Facts and require a network connection, but no Gemini key.

{.next}
Next: [Workouts & fueling →](workouts-and-fueling.md)
