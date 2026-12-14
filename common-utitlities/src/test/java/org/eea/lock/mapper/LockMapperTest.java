package org.eea.lock.mapper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.eea.interfaces.vo.lock.LockVO;
import org.eea.interfaces.vo.lock.enums.LockType;
import org.eea.lock.persistence.domain.Lock;
import org.junit.Test;

/**
 * CWE-502: the lock criteria are stored as JSON, so reading a lock never builds Java objects from
 * the stored bytes.
 */
public class LockMapperTest {

  /** Set when a stored Java object is deserialized, which must never happen. */
  private static boolean deserialized;

  /** The mapper under test; only its two criteria methods are used. */
  private final LockMapper lockMapper = new LockMapper() {
    @Override
    public LockVO entityToClass(Lock entity) {
      return null;
    }

    @Override
    public Lock classToEntity(LockVO model) {
      return null;
    }

    @Override
    public List<Lock> classListToEntity(List<LockVO> model) {
      return null;
    }

    @Override
    public List<LockVO> entityListToClass(List<Lock> entity) {
      return null;
    }
  };

  @Test
  public void criteriaAreStoredAsJsonAndReadBackUnchanged() {
    Map<String, Object> criteria = lockCriteria();
    criteria.put("name", "O'Neill \"dataflow\" \u00e9\n%d");
    LockVO lockVO = new LockVO();
    lockVO.setLockCriteria(criteria);
    Lock lock = new Lock();

    lockMapper.hashMapToByte(lockVO, lock);

    String stored = new String(lock.getLockCriteria(), StandardCharsets.UTF_8);
    assertTrue(stored, stored.startsWith("{"));
    assertTrue(stored, stored.contains("\"datasetId\":1234"));
    assertEquals(criteria, read(lock.getLockCriteria()));
  }

  @Test
  public void lockIsMappedToItsStoredFormAndBack() {
    // the mapper the services use (generated from LockMapper)
    LockMapper generatedMapper = new LockMapperImpl();
    LockVO lockVO =
        new LockVO(new Timestamp(1000L), "user", LockType.METHOD, 42, lockCriteria());

    Lock lock = generatedMapper.classToEntity(lockVO);
    LockVO readBack = generatedMapper.entityToClass(lock);

    assertTrue(new String(lock.getLockCriteria(), StandardCharsets.UTF_8).startsWith("{"));
    assertEquals(lockVO.getId(), lock.getId());
    assertEquals(lockVO.getId(), readBack.getId());
    assertEquals(lockVO.getCreateDate(), readBack.getCreateDate());
    assertEquals(lockVO.getCreatedBy(), readBack.getCreatedBy());
    assertEquals(lockVO.getLockType(), readBack.getLockType());
    assertEquals(lockVO.getLockCriteria(), readBack.getLockCriteria());
  }

  @Test
  public void wholeNumbersComeBackAsLong() {
    Map<String, Object> criteria =
        read(json("{\"datasetId\":5,\"dataflowId\":5000000000,\"released\":false}"));

    assertEquals(5L, criteria.get("datasetId"));
    assertEquals(5000000000L, criteria.get("dataflowId"));
    assertEquals(Boolean.FALSE, criteria.get("released"));
  }

  @Test
  public void storedJavaObjectIsNeverDeserialized() throws IOException {
    deserialized = false;

    Map<String, Object> criteria = read(javaSerialized(new Marker()));

    assertFalse(deserialized);
    assertTrue(criteria.isEmpty());
  }

  @Test
  public void criteriaOfALockStoredBeforeJsonAreLeftEmpty() throws IOException {
    assertTrue(read(javaSerialized(lockCriteria())).isEmpty());
  }

  @Test
  public void storedCriteriaThatAreNotAJsonObjectAreLeftEmpty() {
    for (String stored : Arrays.asList("not json", "[1,2]", "")) {
      assertTrue(stored, read(json(stored)).isEmpty());
    }
  }

  /** The value types the locks use: text, Long ids, a Boolean flag and an empty value. */
  private static Map<String, Object> lockCriteria() {
    Map<String, Object> criteria = new HashMap<>();
    criteria.put("signature", "DatasetControllerImpl.importBigFileData(..)");
    criteria.put("datasetId", 1234L);
    criteria.put("dataflowId", 5000000000L);
    criteria.put("released", Boolean.TRUE);
    criteria.put("preparationCode", null);
    return criteria;
  }

  private Map<String, Object> read(byte[] storedCriteria) {
    Lock lock = new Lock();
    lock.setLockCriteria(storedCriteria);
    LockVO lockVO = new LockVO();
    lockMapper.byteToHashMap(lock, lockVO);
    return lockVO.getLockCriteria();
  }

  private static byte[] json(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  /** The bytes the lock mapper stored before the criteria became JSON. */
  private static byte[] javaSerialized(Object object) throws IOException {
    ByteArrayOutputStream byteOut = new ByteArrayOutputStream();
    try (ObjectOutputStream out = new ObjectOutputStream(byteOut)) {
      out.writeObject(object);
    }
    return byteOut.toByteArray();
  }

  /** Stands for any class an altered lock row could name: reading it would run its code. */
  private static class Marker implements Serializable {

    private static final long serialVersionUID = 1L;

    private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
      in.defaultReadObject();
      deserialized = true;
    }
  }
}
