#include <gtk/gtk.h>
#include <webkit2/webkit2.h>
#include <stdlib.h>
#include <string.h>
#include <libgen.h>
#include <unistd.h>

static gboolean on_delete_event(GtkWidget *widget, GdkEvent *event, gpointer data) {
    (void)widget;
    (void)event;
    (void)data;
    gtk_main_quit();
    return FALSE;
}

int main(int argc, char *argv[]) {
    /* Prevent WebKit2GTK 4.1 Wayland/Intel DMA-BUF black-tile compositing artifacts */
    g_setenv("WEBKIT_DISABLE_DMABUF_RENDERER", "1", FALSE);

    gtk_init(&argc, &argv);

    const char *url = (argc > 1 && argv[1][0] != '\0') ? argv[1] : "http://127.0.0.1:48731";

    GtkSettings *gtk_settings = gtk_settings_get_default();
    if (gtk_settings != NULL) {
        g_object_set(gtk_settings, "gtk-application-prefer-dark-theme", TRUE, NULL);
    }

    GtkWidget *window = gtk_window_new(GTK_WINDOW_TOPLEVEL);
    gtk_window_set_title(GTK_WINDOW(window), "Lirava Music");
    gtk_window_set_default_size(GTK_WINDOW(window), 1360, 860);
    gtk_widget_set_size_request(window, 960, 620);
    gtk_window_set_position(GTK_WINDOW(window), GTK_WIN_POS_CENTER);

    /* Load app icon relative to executable if available */
    char exe_path[4096];
    ssize_t len = readlink("/proc/self/exe", exe_path, sizeof(exe_path) - 1);
    if (len > 0) {
        exe_path[len] = '\0';
        char *bin_dir = dirname(exe_path);
        char icon_path[4096];
        snprintf(icon_path, sizeof(icon_path), "%s/assets/lirava-icon.svg", bin_dir);
        if (access(icon_path, F_OK) != 0) {
            snprintf(icon_path, sizeof(icon_path), "%s/../assets/lirava-icon.svg", bin_dir);
        }
        if (access(icon_path, F_OK) == 0) {
            gtk_window_set_icon_from_file(GTK_WINDOW(window), icon_path, NULL);
        }
    }

    GdkRGBA bg = {0.122, 0.122, 0.122, 1.0};

    WebKitSettings *settings = webkit_settings_new();
    g_object_set(
        settings,
        "enable-developer-extras", TRUE,
        "enable-smooth-scrolling", TRUE,
        "javascript-can-access-clipboard", TRUE,
        "enable-webaudio", TRUE,
        "enable-mediasource", TRUE,
        "media-playback-requires-user-gesture", FALSE,
        NULL
    );

    WebKitWebView *web_view = WEBKIT_WEB_VIEW(webkit_web_view_new_with_settings(settings));
    webkit_web_view_set_background_color(web_view, &bg);
    gtk_container_add(GTK_CONTAINER(window), GTK_WIDGET(web_view));

    g_signal_connect(window, "delete-event", G_CALLBACK(on_delete_event), NULL);
    g_signal_connect(window, "destroy", G_CALLBACK(gtk_main_quit), NULL);

    webkit_web_view_load_uri(web_view, url);
    gtk_widget_show_all(window);
    gtk_main();

    g_object_unref(settings);
    return 0;
}
