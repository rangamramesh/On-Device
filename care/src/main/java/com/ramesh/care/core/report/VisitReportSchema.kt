package com.ramesh.care.core.report

/**
 * The JSON shape the language model must produce, as a JSON Schema for constrained decoding
 * (LiteRT-LM's `ResponseFormat.json`, backed by LLGuidance). With it, every token the model emits
 * keeps the output valid against this schema, so the JSON always parses (unless the answer is cut
 * off by the token limit, which [VisitReportExtractor] handles).
 *
 * Kept deliberately small: flat objects, enums for categories, bounded arrays. Small on-device
 * models follow a simple schema far more reliably than a deep one.
 */
object VisitReportSchema {

    const val MAX_VITALS = 12
    const val MAX_ITEMS = 15

    val json: String = buildSchema()

    private fun enumList(values: List<String>) = values.joinToString(",") { "\"$it\"" }

    private fun buildSchema(): String {
        val vitalTypes = enumList(VitalType.entries.map { it.jsonName })
        val taskCategories = enumList(CareTaskCategory.entries.map { it.jsonName })
        val observationCategories = enumList(ObservationCategory.entries.map { it.jsonName })
        return """
        {
          "type": "object",
          "properties": {
            "patient_name": {"type": ["string", "null"]},
            "vitals": {
              "type": "array",
              "maxItems": $MAX_VITALS,
              "items": {
                "type": "object",
                "properties": {
                  "type": {"type": "string", "enum": [$vitalTypes]},
                  "value": {"type": "number"},
                  "value2": {"type": ["number", "null"]},
                  "unit": {"type": ["string", "null"]}
                },
                "required": ["type", "value", "value2", "unit"],
                "additionalProperties": false
              }
            },
            "care_tasks": {
              "type": "array",
              "maxItems": $MAX_ITEMS,
              "items": {
                "type": "object",
                "properties": {
                  "category": {"type": "string", "enum": [$taskCategories]},
                  "description": {"type": "string"}
                },
                "required": ["category", "description"],
                "additionalProperties": false
              }
            },
            "observations": {
              "type": "array",
              "maxItems": $MAX_ITEMS,
              "items": {
                "type": "object",
                "properties": {
                  "category": {"type": "string", "enum": [$observationCategories]},
                  "text": {"type": "string"}
                },
                "required": ["category", "text"],
                "additionalProperties": false
              }
            },
            "patient_statements": {"type": "array", "maxItems": $MAX_ITEMS, "items": {"type": "string"}},
            "follow_ups": {"type": "array", "maxItems": $MAX_ITEMS, "items": {"type": "string"}}
          },
          "required": ["patient_name", "vitals", "care_tasks", "observations", "patient_statements", "follow_ups"],
          "additionalProperties": false
        }
        """.trimIndent()
    }
}
