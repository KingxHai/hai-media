using System.Text.Json;

namespace Jellyfin.Plugin.HaiMedia.Done;

/// <summary>The "done" marks in the plugin's data folder (done.json). Small, so read once and rewritten whole.</summary>
public sealed class DoneStore
{
    private static readonly JsonSerializerOptions Options = new(JsonSerializerDefaults.Web) { WriteIndented = false };
    private readonly object _lock = new();
    private List<DoneMark>? _marks;

    private static string FilePath
    {
        get
        {
            var dir = Plugin.Instance?.DataFolderPath ?? Path.GetTempPath();
            Directory.CreateDirectory(dir);
            return Path.Combine(dir, "done.json");
        }
    }

    public List<DoneMark> All()
    {
        lock (_lock) return new List<DoneMark>(Load());
    }

    public void Update(Func<List<DoneMark>, List<DoneMark>> change)
    {
        lock (_lock)
        {
            var next = change(new List<DoneMark>(Load()));
            _marks = next;
            var tmp = FilePath + ".tmp";
            File.WriteAllText(tmp, JsonSerializer.Serialize(next, Options));
            File.Move(tmp, FilePath, overwrite: true);
        }
    }

    private List<DoneMark> Load()
    {
        if (_marks is not null) return _marks;
        try
        {
            _marks = File.Exists(FilePath) ? JsonSerializer.Deserialize<List<DoneMark>>(File.ReadAllText(FilePath), Options) ?? new() : new();
        }
        catch (JsonException)
        {
            _marks = new();
        }

        return _marks;
    }
}
