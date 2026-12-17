# Regole R8 per la build di release.
# Room e kotlinx.serialization includono già le proprie regole consumer;
# qui si aggiunge solo ciò che serve in più.

# Mantiene i nomi delle classi serializzate nei backup (sicurezza in più oltre alle regole di libreria).
-keepclassmembers @kotlinx.serialization.Serializable class it.alessiobassetto.expenses.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
