// SPDX-License-Identifier: EPL-2.0
//! Line-delimited test transport. A missing vector means that this peer is offline.
use huly_crdt::Document;
use serde::Deserialize;
use serde_json::json;
use std::io::{self, BufRead, Write};

#[derive(Deserialize)]
struct Tick {
    edit: Option<String>,
    command: Option<serde_json::Value>,
    incoming: Option<Vec<u8>>,
    vector: Option<Vec<u8>>,
    finish: bool,
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let doc = Document::new();
    let mut output = io::stdout().lock();
    let mut edits = 0_u32;
    for line in io::stdin().lock().lines() {
        let tick: Tick = serde_json::from_str(&line?)?;
        if let Some(text) = tick.edit {
            doc.splice("content", &[0, 0], 0, 0, &text)?;
            edits += 1;
        }
        if let Some(bytes) = tick.incoming {
            doc.apply(&bytes)?
        }
        let mut response = json!({"edits":edits});
        if let Some(command) = tick.command {
            response["operation"] = json!(doc.structure("content", &command)?);
        }
        if let Some(vector) = tick.vector {
            response["vector"] = json!(doc.vector());
            response["delta"] = json!(doc.delta(&vector)?);
        }
        if tick.finish {
            response["tree"] = doc.markup("content", false)?;
        }
        writeln!(output, "{response}")?;
        output.flush()?;
    }
    Ok(())
}
