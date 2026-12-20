using System.Reflection;
using System.Runtime.Loader;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;
using Newtonsoft.Json.Linq;

namespace Jellyfin.Plugin.HaiMedia.Injection;

/// <summary>
/// Registers an index.html transformation with the File Transformation plugin
/// (https://github.com/IAmParadox27/jellyfin-plugin-file-transformation). It's called by reflection because
/// plugins live in separate load contexts; Newtonsoft.Json is shared from the server, so JObject crosses fine.
/// </summary>
public class InjectionService : IHostedService
{
    private static readonly Guid TransformationId = Guid.Parse("0d3c2b1e-6f2a-4b8e-9c55-48d1a6f0b7e1");
    private readonly ILogger<InjectionService> _logger;

    public InjectionService(ILogger<InjectionService> logger)
    {
        _logger = logger;
    }

    public static bool FileTransformationFound { get; private set; }

    public static bool Registered { get; private set; }

    public Task StartAsync(CancellationToken cancellationToken)
    {
        try
        {
            var ft = AssemblyLoadContext.All.SelectMany(c => c.Assemblies)
                .FirstOrDefault(a => a.FullName?.Contains(".FileTransformation", StringComparison.Ordinal) ?? false);
            var iface = ft?.GetType("Jellyfin.Plugin.FileTransformation.PluginInterface");
            var register = iface?.GetMethod("RegisterTransformation");
            FileTransformationFound = register is not null;
            if (register is null)
            {
                _logger.LogInformation("Hai Media: File Transformation not installed; using the built-in request-time injection.");
                return Task.CompletedTask;
            }

            var payload = new JObject
            {
                ["id"] = TransformationId.ToString(),
                ["fileNamePattern"] = "index.html$",
                ["callbackAssembly"] = typeof(IndexTransformer).Assembly.FullName,
                ["callbackClass"] = typeof(IndexTransformer).FullName,
                ["callbackMethod"] = nameof(IndexTransformer.Transform),
            };
            register.Invoke(null, [payload]);
            Registered = true;
            _logger.LogInformation("Hai Media: index.html injection registered (assets {Version})", WebAssets.Version);
        }
        catch (Exception e)
        {
            _logger.LogError(e, "Hai Media: registering the index.html injection failed");
        }

        return Task.CompletedTask;
    }

    public Task StopAsync(CancellationToken cancellationToken) => Task.CompletedTask;
}
