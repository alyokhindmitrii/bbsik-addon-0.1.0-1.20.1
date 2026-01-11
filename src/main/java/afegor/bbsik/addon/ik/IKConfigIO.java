package afegor.bbsik.addon.ik;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import mchorse.bbs_mod.BBSMod;
import mchorse.bbs_mod.data.DataParser;
import mchorse.bbs_mod.data.DataToString;
import mchorse.bbs_mod.data.types.BaseType;
import mchorse.bbs_mod.data.types.ByteType;
import mchorse.bbs_mod.data.types.DoubleType;
import mchorse.bbs_mod.data.types.IntType;
import mchorse.bbs_mod.data.types.MapType;
import mchorse.bbs_mod.data.types.LongType;
import mchorse.bbs_mod.data.types.ListType;
import mchorse.bbs_mod.data.types.StringType;
import mchorse.bbs_mod.resources.Link;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collection;

public final class IKConfigIO
{
    private IKConfigIO() {}

    private static BaseType gsonToBbsType(JsonElement element)
    {
        if (element == null || element instanceof JsonNull)
        {
            return null;
        }

        if (element.isJsonObject())
        {
            MapType map = new MapType(false);
            JsonObject obj = element.getAsJsonObject();

            for (var entry : obj.entrySet())
            {
                BaseType child = gsonToBbsType(entry.getValue());
                if (child != null)
                {
                    map.put(entry.getKey(), child);
                }
            }

            return map;
        }

        if (element.isJsonArray())
        {
            ListType list = new ListType();
            JsonArray arr = element.getAsJsonArray();

            for (JsonElement item : arr)
            {
                BaseType child = gsonToBbsType(item);
                if (child != null)
                {
                    list.add(child);
                }
            }

            return list;
        }

        if (element.isJsonPrimitive())
        {
            JsonPrimitive prim = element.getAsJsonPrimitive();

            if (prim.isBoolean())
            {
                return new ByteType(prim.getAsBoolean());
            }

            if (prim.isString())
            {
                return new StringType(prim.getAsString());
            }

            if (prim.isNumber())
            {
                // Important: Gson keeps the original numeric token as string (LazilyParsedNumber),
                // so we can preserve 0 vs 0.0 when converting.
                String raw = prim.getAsString();
                if (raw.indexOf('.') >= 0 || raw.indexOf('e') >= 0 || raw.indexOf('E') >= 0)
                {
                    try
                    {
                        return new DoubleType(Double.parseDouble(raw));
                    }
                    catch (Exception ignored)
                    {
                        return new DoubleType(prim.getAsDouble());
                    }
                }

                try
                {
                    long value = Long.parseLong(raw);
                    if (value <= Integer.MAX_VALUE && value >= Integer.MIN_VALUE)
                    {
                        return new IntType((int) value);
                    }
                    return new LongType(value);
                }
                catch (Exception ignored)
                {
                    // Fallback (can happen for very large values)
                    return new DoubleType(prim.getAsDouble());
                }
            }
        }

        return null;
    }

    private static String indentMultiline(String value, String indent)
    {
        if (value == null || value.isEmpty())
        {
            return value;
        }

        return value.replace("\n", "\n" + indent);
    }

    private static int skipWs(String s, int i, int end)
    {
        while (i < end)
        {
            char c = s.charAt(i);
            if (c != ' ' && c != '\t' && c != '\r' && c != '\n')
            {
                break;
            }
            i++;
        }
        return i;
    }

    private static int scanStringEnd(String s, int i, int end)
    {
        // i points at opening quote
        boolean escape = false;
        i++;

        while (i < end)
        {
            char c = s.charAt(i);
            if (escape)
            {
                escape = false;
                i++;
                continue;
            }

            if (c == '\\')
            {
                escape = true;
                i++;
                continue;
            }

            if (c == '"')
            {
                return i + 1;
            }

            i++;
        }

        return end;
    }

    private static String unescapeJsonString(String s)
    {
        // Minimal unescape for keys (" and \\). Keys in our configs are plain anyway.
        return s.replace("\\\"", "\"").replace("\\\\", "\\");
    }

    private static int scanValueEnd(String s, int i, int end)
    {
        i = skipWs(s, i, end);

        if (i >= end)
        {
            return end;
        }

        char start = s.charAt(i);

        if (start == '"')
        {
            return scanStringEnd(s, i, end);
        }

        if (start == '{' || start == '[')
        {
            int depthCurly = 0;
            int depthBracket = 0;
            boolean inString = false;
            boolean escape = false;

            while (i < end)
            {
                char c = s.charAt(i);

                if (inString)
                {
                    if (escape)
                    {
                        escape = false;
                    }
                    else if (c == '\\')
                    {
                        escape = true;
                    }
                    else if (c == '"')
                    {
                        inString = false;
                    }

                    i++;
                    continue;
                }

                if (c == '"')
                {
                    inString = true;
                    i++;
                    continue;
                }

                if (c == '{') depthCurly++;
                if (c == '}') depthCurly--;
                if (c == '[') depthBracket++;
                if (c == ']') depthBracket--;

                i++;

                if (depthCurly == 0 && depthBracket == 0)
                {
                    return i;
                }
            }

            return end;
        }

        // Number / true / false / null
        while (i < end)
        {
            char c = s.charAt(i);
            if (c == ',' || c == '}' || c == '\n' || c == '\r')
            {
                break;
            }
            i++;
        }
        return i;
    }

    private static String removeTopLevelKey(String json, String key)
    {
        if (json == null || json.isEmpty())
        {
            return json;
        }

        int startObj = json.indexOf('{');
        int endObj = json.lastIndexOf('}');

        if (startObj < 0 || endObj <= startObj)
        {
            return json;
        }

        int i = startObj + 1;
        int end = endObj;
        int depthCurly = 1;
        int depthBracket = 0;
        boolean inString = false;
        boolean escape = false;

        while (i < end)
        {
            char c = json.charAt(i);

            if (inString)
            {
                if (escape)
                {
                    escape = false;
                }
                else if (c == '\\')
                {
                    escape = true;
                }
                else if (c == '"')
                {
                    inString = false;
                }

                i++;
                continue;
            }

            if (c == '"')
            {
                // Potential key at depth 1
                int keyStart = i;
                int keyEnd = scanStringEnd(json, i, end);
                String foundKey = unescapeJsonString(json.substring(i + 1, Math.max(i + 1, keyEnd - 1)));

                int j = skipWs(json, keyEnd, end);
                if (j < end && json.charAt(j) == ':' && depthCurly == 1 && depthBracket == 0)
                {
                    if (key.equals(foundKey))
                    {
                        int valueStart = j + 1;
                        int valueEnd = scanValueEnd(json, valueStart, end);
                        int afterValue = skipWs(json, valueEnd, end);

                        int removeStart = keyStart;
                        int removeEnd = valueEnd;

                        // Prefer removing trailing comma if present
                        if (afterValue < end && json.charAt(afterValue) == ',')
                        {
                            removeEnd = afterValue + 1;
                        }
                        else
                        {
                            // Otherwise remove the preceding comma
                            int back = keyStart - 1;
                            while (back > startObj && Character.isWhitespace(json.charAt(back))) back--;
                            if (back > startObj && json.charAt(back) == ',')
                            {
                                removeStart = back;
                            }
                        }

                        // Trim trailing whitespace/newlines after removal point
                        while (removeEnd < end && (json.charAt(removeEnd) == ' ' || json.charAt(removeEnd) == '\t')) removeEnd++;

                        return json.substring(0, removeStart) + json.substring(removeEnd);
                    }
                }

                inString = true;
                i++;
                continue;
            }

            if (c == '{') depthCurly++;
            if (c == '}') depthCurly--;
            if (c == '[') depthBracket++;
            if (c == ']') depthBracket--;

            i++;
        }

        return json;
    }

    private static String appendEntryAtEnd(String json, String entry)
    {
        int startObj = json.indexOf('{');
        int endObj = json.lastIndexOf('}');

        if (startObj < 0 || endObj <= startObj)
        {
            return "{\n" + entry + "\n}\n";
        }

        String head = json.substring(0, endObj);
        String tail = json.substring(endObj);

        // Remove trailing whitespace in head
        int trim = head.length();
        while (trim > 0 && Character.isWhitespace(head.charAt(trim - 1))) trim--;
        head = head.substring(0, trim);

        // Decide if we need a comma (object already has some content)
        boolean hasProps = false;
        for (int i = startObj + 1; i < head.length(); i++)
        {
            if (!Character.isWhitespace(head.charAt(i)))
            {
                hasProps = true;
                break;
            }
        }

        String insert = (hasProps ? ",\n" : "\n") + entry + "\n";

        return head + insert + tail;
    }

    public static boolean isBlockbenchModel(String modelId)
    {
        if (modelId == null || modelId.isEmpty())
        {
            return false;
        }

        /*
         * In BBS, a "Blockbench" model is any model folder that contains a .bbs.json file.
         * The file name is not guaranteed to be "model.bbs.json" (e.g. "exported._bbs.json").
         */
        Link folder = Link.assets("models/" + modelId);
        Collection<Link> links = BBSMod.getProvider().getLinksFromPath(folder, true);

        for (Link link : links)
        {
            if (link != null && link.path.endsWith(".bbs.json"))
            {
                return true;
            }
        }

        return false;
    }

    public static File getModelConfigFile(String modelId)
    {
        if (modelId == null || modelId.isEmpty())
        {
            return null;
        }

        return BBSMod.getProvider().getFile(Link.assets("models/" + modelId).combine("config.json"));
    }

    public static IKConfig read(String modelId)
    {
        File file = getModelConfigFile(modelId);

        if (file == null || !file.exists())
        {
            return new IKConfig();
        }

        try
        {
            String text = Files.readString(file.toPath(), StandardCharsets.UTF_8);
            BaseType data = DataParser.parse(text);

            if (data != null && data.isMap())
            {
                return IKConfig.fromRoot(data.asMap());
            }
        }
        catch (Exception ignored)
        {}

        return new IKConfig();
    }

    public static void writeMerged(String modelId, IKConfig config)
    {
        File file = getModelConfigFile(modelId);

        if (file == null)
        {
            return;
        }

        try
        {
            Files.createDirectories(file.toPath().getParent());

            IKConfig safe = config == null ? new IKConfig() : config;
            MapType root = new MapType(false);

            if (file.exists())
            {
                String original = null;

                try
                {
                    original = Files.readString(file.toPath(), StandardCharsets.UTF_8);
                }
                catch (Exception ignored)
                {
                    original = null;
                }

                boolean loadedFromGson = false;
                if (original != null && !original.isEmpty())
                {
                    try
                    {
                        JsonElement json = JsonParser.parseString(original);
                        if (json != null && json.isJsonObject())
                        {
                            JsonObject obj = json.getAsJsonObject();
                            for (var entry : obj.entrySet())
                            {
                                if (IKConstants.IK_KEY.equals(entry.getKey()))
                                {
                                    continue;
                                }

                                BaseType value = gsonToBbsType(entry.getValue());
                                if (value != null)
                                {
                                    root.put(entry.getKey(), value);
                                }
                            }
                            loadedFromGson = true;
                        }
                    }
                    catch (Exception ignored)
                    {
                        loadedFromGson = false;
                    }
                }

                // Fallback: keep behavior for non-JSON or legacy formats.
                if (!loadedFromGson && original != null && !original.isEmpty())
                {
                    try
                    {
                        BaseType parsed = DataParser.parse(original);
                        if (parsed instanceof MapType parsedMap)
                        {
                            for (var entry : parsedMap)
                            {
                                if (IKConstants.IK_KEY.equals(entry.getKey()))
                                {
                                    continue;
                                }
                                if (entry.getValue() != null)
                                {
                                    root.put(entry.getKey(), entry.getValue().copy());
                                }
                            }
                        }
                    }
                    catch (Exception ignored)
                    {
                        // Keep empty root; avoid log spam.
                    }
                }
            }

            // Must be the last top-level key for readability.
            root.put(IKConstants.IK_KEY, safe.toSectionData());

            String out = DataToString.toString(root, true);
            Files.writeString(file.toPath(), out + "\n", StandardCharsets.UTF_8);
        }
        catch (Exception ignored)
        {
            // Fallback: if anything goes wrong, do nothing (no runtime spam per requirements).
        }
    }
}
