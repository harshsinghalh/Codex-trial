// SPDX-License-Identifier: EPL-2.0
use crate::{Error, Result, events, registry::Registry};
use rdkafka::{
    ClientConfig,
    consumer::{CommitMode, Consumer, StreamConsumer},
    message::{Headers, Message},
    topic_partition_list::{Offset, TopicPartitionList},
};
use std::sync::Arc;
use url::Url;
pub struct Broker {
    consumer: Arc<StreamConsumer>,
    front: Url,
    db: Registry,
}
impl Broker {
    pub fn connect(
        brokers: &str,
        topic: &str,
        group: &str,
        ca: Option<&str>,
        front: Url,
        db: Registry,
    ) -> Result<Self> {
        huly_rpc::endpoint(&front).map_err(|_| Error::Config)?;
        if front.scheme() != "https"
            || front.query().is_some()
            || front.as_str().len() > 512
            || brokers.trim().is_empty()
            || topic.is_empty()
            || group.is_empty()
        {
            return Err(Error::Config);
        }
        let mut cfg = ClientConfig::new();
        cfg.set("bootstrap.servers", brokers)
            .set("group.id", group)
            .set("enable.auto.commit", "false")
            .set("enable.auto.offset.store", "false")
            .set("auto.offset.reset", "earliest")
            .set("allow.auto.create.topics", "false")
            .set("isolation.level", "read_committed")
            .set("queued.max.messages.kbytes", "16384");
        if let Some(ca) = ca {
            cfg.set("security.protocol", "ssl")
                .set("ssl.ca.location", ca);
        }
        let consumer: StreamConsumer = cfg.create().map_err(|_| Error::Config)?;
        consumer.subscribe(&[topic]).map_err(|_| Error::Broker)?;
        Ok(Self {
            consumer: Arc::new(consumer),
            front,
            db,
        })
    }
    /// A commit or storage failure stops the reader. Never commit past a failed delivery write.
    pub async fn consume_next(&mut self) -> Result<usize> {
        let msg = self.consumer.recv().await.map_err(|_| Error::Broker)?;
        let mut entries = msg
            .headers()
            .into_iter()
            .flat_map(|h| h.iter())
            .filter(|h| h.key == "workspace");
        let workspace = match entries.next() {
            Some(first) if entries.next().is_none() => first.value,
            Some(_) => None,
            None => msg.key(),
        };
        let decoded = events::decode(
            &self.front,
            workspace.unwrap_or_default(),
            msg.payload().unwrap_or_default(),
        );
        let mut offsets = TopicPartitionList::new();
        offsets
            .add_partition_offset(
                msg.topic(),
                msg.partition(),
                Offset::Offset(msg.offset() + 1),
            )
            .map_err(|_| Error::Broker)?;
        let at = msg
            .timestamp()
            .to_millis()
            .filter(|t| *t > 0)
            .map(|v| v / 1000);
        drop(msg);
        let queued = match decoded {
            Ok(Some(event)) => self.db.enqueue_at(event, at).await?,
            Ok(None) => 0,
            Err(Error::Input) => {
                eprintln!("Rejected malformed notification record");
                0
            }
            Err(e) => return Err(e),
        };
        let consumer = self.consumer.clone();
        tokio::task::spawn_blocking(move || consumer.commit(&offsets, CommitMode::Sync))
            .await
            .map_err(|_| Error::Broker)?
            .map_err(|_| Error::Broker)?;
        Ok(queued)
    }
    pub async fn run(mut self) -> Result<()> {
        loop {
            self.consume_next().await?;
        }
    }
}
