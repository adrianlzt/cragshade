# La brújula nativa se expone a la web con addJavascriptInterface: R8 no debe quitar ni renombrar sus métodos.
-keepclassmembers class com.adrianlzt.cragshade.NativeCompass {
    @android.webkit.JavascriptInterface <methods>;
}
