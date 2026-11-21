namespace SendDart;

/// <summary>
/// Options for POST /audiences/:id/contacts/import with a header
/// <see cref="Mapping"/>. Set exactly one of <see cref="Csv"/> (inline, max 5 MB
/// / 10,000 rows) or <see cref="StorageKey"/> (from
/// <c>ContactImportCreateUploadAsync</c>).
/// </summary>
public class ContactImportOptions
{
    public string? Csv { get; set; }

    public string? StorageKey { get; set; }

    /// <summary>Name recorded for the archived copy (inline mode; default <c>contacts.csv</c>).</summary>
    public string? FileName { get; set; }

    /// <summary><c>upsert</c> (default) | <c>skip</c>.</summary>
    public string? OnConflict { get; set; }

    /// <summary>False = strict mode (unknown columns are ignored, not registered).</summary>
    public bool? CreateProperties { get; set; }

    /// <summary>Also add every imported email to this segment of the audience.</summary>
    public string? SegmentId { get; set; }

    /// <summary>
    /// CSV header → <c>email</c>, <c>first_name</c>, <c>last_name</c>,
    /// <c>unsubscribed</c>, <c>ignore</c> or a property key. Exactly one column
    /// must be <c>email</c>; a field may be used once.
    /// </summary>
    public IDictionary<string, string>? Mapping { get; set; }
}
