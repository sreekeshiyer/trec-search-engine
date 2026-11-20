package ie.tcd.cs7is3;

import ie.tcd.cs7is3.retrieval.RetrievalMain;

/**
 * End-to-end integration driver for the TREC Search Engine.
 * It delegates to {@link RetrievalMain} so {@code mvn exec:java} and the executable
 * JAR use the latest production pipeline.
 */
public class App {

    public static void main(String[] args) throws Exception {
        String[] productionArgs;
        if (args.length == 0) {
            productionArgs = new String[]{
                    "trec", "data", "topics", "index", "results",
                    "--fields", "title^2,content"
            };
        } else if (args.length >= 1 && args[0].equalsIgnoreCase("trec")) {
            productionArgs = args;
        } else {
            productionArgs = new String[]{
                    "trec", args.length > 0 ? args[0] : "data",
                    "topics", "index", "results",
                    "--fields", "title^2,content"
            };
        }

        RetrievalMain.main(productionArgs);
    }
}
