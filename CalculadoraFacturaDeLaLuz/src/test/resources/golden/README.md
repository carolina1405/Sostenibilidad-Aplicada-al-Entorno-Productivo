# Golden tests de facturas PVPC

No hay facturas reales anonimizadas en el repositorio, por lo que no se incluye
un golden test activo ni se inventan importes esperados. Para añadir un caso,
aporta un directorio con:

- `consumo.csv`: lecturas horarias anonimizadas, con zona/desplazamiento horario.
- `precios-esios.csv`: precios horarios originales o exportados oficialmente,
  con indicador, geo_id, zona y rango consultado.
- `regla.properties`: versión/vigencia, territorio, tarifa, tarifas de potencia,
  impuestos, alquiler y fuentes oficiales o contractuales estructuradas por campo.
- `factura-esperada.csv`: cada línea de la factura, base imponible, impuestos,
  total, unidades y reglas de redondeo que aparecen en la factura aportada.
- `README.txt`: fecha de factura, periodo facturado y notas sobre las diferencias
  entre el documento original y los datos anonimizados.

Elimina nombre, dirección, CUPS, DNI, cuenta bancaria y cualquier otro dato
personal. Conserva los importes y condiciones necesarios para reproducir el
cálculo. No publiques los documentos sin autorización.
