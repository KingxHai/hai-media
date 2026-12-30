using System.Text.Json;

namespace Jellyfin.Plugin.HaiMedia.Announce;

/// <summary>The announcements in the plugin's data folder (announcements.json). Small, so read once and rewritten whole.</summary>
public sealed class AnnounceStore
{
    private static readonly JsonSerializerOptions Options = new(JsonSerializerDefaults.Web) { WriteIndented = false };
    private readonly object _lock = new();
    private List<Announcement>? _items;

    private static string FilePath
    {
        get
        {
            var dir = Plugin.Instance?.DataFolderPath ?? Path.GetTempPath();
            Directory.CreateDirectory(dir);
            return Path.Combine(dir, "announcements.json");
        }
    }

    public List<Announcement> All()
    {
        lock (_lock) return new List<Announcement>(Load());
    }

    public void Update(Func<List<Announcement>, List<Announcement>> change)
    {
        lock (_lock)
        {
            var next = change(new List<Announcement>(Load()));
            _items = next;
            var tmp = FilePath + ".tmp";
            File.WriteAllText(tmp, JsonSerializer.Serialize(next, Options));
            File.Move(tmp, FilePath, overwrite: true);
        }
    }

    private List<Announcement> Load()
    {
        if (_items is not null) return _items;
        try
        {
            _items = File.Exists(FilePath) ? JsonSerializer.Deserialize<List<Announcement>>(File.ReadAllText(FilePath), Options) ?? new() : new();
        }
        catch (JsonException)
        {
            _items = new();
        }

        return _items;
    }
}
