using System.Text.Json;
using System.Text.Json.Serialization;

namespace SendDart;

/// <summary>Shared serializer settings for every API request/response.</summary>
internal static class SendDartJson
{
    public static readonly JsonSerializerOptions Options = new(JsonSerializerDefaults.Web)
    {
        // All model properties carry explicit [JsonPropertyName] attributes;
        // snake_case is the fallback policy so any unannotated member still
        // matches the wire format.
        PropertyNamingPolicy = JsonNamingPolicy.SnakeCaseLower,
        DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull,
    };
}

/// <summary>
/// Reads an id the API may send as a JSON string OR a number (older received
/// emails stored attachment ids as numbers) into a string, so one such row can
/// not fail the decode of a whole email. Always written as a string.
/// </summary>
internal sealed class StringOrNumberConverter : JsonConverter<string?>
{
    public override bool HandleNull => true;

    public override string? Read(ref Utf8JsonReader reader, Type typeToConvert, JsonSerializerOptions options)
    {
        switch (reader.TokenType)
        {
            case JsonTokenType.Null:
                return null;
            case JsonTokenType.String:
                return reader.GetString();
            case JsonTokenType.Number:
                using (var number = JsonDocument.ParseValue(ref reader))
                {
                    return number.RootElement.GetRawText();
                }
            default:
                throw new JsonException($"Expected a string or a number for an id, got {reader.TokenType}.");
        }
    }

    public override void Write(Utf8JsonWriter writer, string? value, JsonSerializerOptions options)
    {
        if (value is null) writer.WriteNullValue();
        else writer.WriteStringValue(value);
    }
}
